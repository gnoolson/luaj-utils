package gnoolson.luaj_utils.promise;

import gnoolson.luaj_utils.LuaArgUtils;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaFunction;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.lib.OneArgFunction;
import org.luaj.vm2.lib.ThreeArgFunction;
import org.luaj.vm2.lib.TwoArgFunction;

public class PromiseLuaTable extends LuaTable {

    public enum State {
        PENDING("pending"),
        FULFILLED("fulfilled"),
        REJECTED("rejected");

        State(String text) {
            this.text = text;
        }

        final String text;
    }

    public interface SafeCallbackExecutor {
        Varargs execute(LuaFunction callback, LuaValue... args);
    }

    private static final AndThenFunction AND_THEN_FUNCTION = new AndThenFunction();
    private static final CatchFunction CATCH_FUNCTION = new CatchFunction();
    private static final GetStateFunction GET_STATE_FUNCTION = new GetStateFunction();
    private static final GetResultFunction GET_RESULT_FUNCTION = new GetResultFunction();
    private final SafeCallbackExecutor safeCallbackExecutor;
    private State state;
    private LuaFunction resultCallbackFunction;
    private LuaFunction errorCallbackFunction;
    private LuaValue result;

    public PromiseLuaTable(SafeCallbackExecutor safeCallbackExecutor) {
        this.safeCallbackExecutor = safeCallbackExecutor;
        this.state = State.PENDING;

        set("andThen", AND_THEN_FUNCTION);
        set("catch", CATCH_FUNCTION);
        set("getState", GET_STATE_FUNCTION);
        set("getResult", GET_RESULT_FUNCTION);
    }

    public void resolve(LuaValue result) {
        LuaFunction callbackToRun = null;
        synchronized (this) {
            if (this.state != State.PENDING) {
                return;
            }
            this.state = State.FULFILLED;
            this.result = result;

            callbackToRun = this.resultCallbackFunction;
            this.resultCallbackFunction = null;
            this.errorCallbackFunction = null;
        }

        if (callbackToRun != null) {
            safeCallbackExecutor.execute(callbackToRun, result);
        }
    }

    public void reject(LuaValue err) {
        LuaFunction callbackToRun = null;
        synchronized (this) {
            if (this.state != State.PENDING) {
                return;
            }
            this.state = State.REJECTED;
            this.result = err;

            callbackToRun = this.errorCallbackFunction;
            this.resultCallbackFunction = null;
            this.errorCallbackFunction = null;
        }

        if (callbackToRun != null) {
            safeCallbackExecutor.execute(callbackToRun, err);
        }
    }

    public static class CatchFunction extends TwoArgFunction {
        @Override
        public LuaValue call(LuaValue self, LuaValue callbackLuaValue) {
            PromiseLuaTable promise = LuaArgUtils.getSelfFromFunctionArgs(self);
            LuaFunction callbackFunction = LuaArgUtils.getFunctionFromFunctionArgs(callbackLuaValue, 2, "callbackFunction");

            LuaValue immediateErr = null;
            synchronized (promise) {
                if (promise.errorCallbackFunction != null) {
                    throw new LuaError("Error callback has already been set");
                }

                if (promise.state == State.REJECTED) {
                    immediateErr = promise.result;
                } else if (promise.state == State.PENDING) {
                    promise.errorCallbackFunction = callbackFunction;
                }
            }

            if (immediateErr != null) {
                promise.safeCallbackExecutor.execute(callbackFunction, immediateErr);
            }
            return self;
        }
    }

    public static class AndThenFunction extends ThreeArgFunction {
        @Override
        public LuaValue call(LuaValue self, LuaValue resultCallbackLuaValue, LuaValue errorCallbackLuaValue) {
            PromiseLuaTable promise = LuaArgUtils.getSelfFromFunctionArgs(self);
            LuaFunction onFulfilled = LuaArgUtils.getFunctionFromFunctionArgs(resultCallbackLuaValue, 2, "resultCallbackFunction");

            LuaFunction onRejected = null;
            if (!errorCallbackLuaValue.isnil()) {
                onRejected = LuaArgUtils.checkFunction(errorCallbackLuaValue, 3, "errorCallbackFunction");
            }

            LuaFunction immediateCallback = null;
            LuaValue immediateArg = null;

            synchronized (promise) {
                if (promise.resultCallbackFunction != null) {
                    throw new LuaError("Result callback has already been set");
                }

                if (onRejected != null && promise.errorCallbackFunction != null) {
                    throw new LuaError("Error callback has already been set");
                }

                if (promise.state == State.FULFILLED) {
                    immediateCallback = onFulfilled;
                    immediateArg = promise.result;
                } else if (promise.state == State.REJECTED) {
                    if (onRejected != null) {
                        immediateCallback = onRejected;
                        immediateArg = promise.result;
                    }
                } else {
                    promise.resultCallbackFunction = onFulfilled;
                    if (onRejected != null) {
                        promise.errorCallbackFunction = onRejected;
                    }
                }
            }

            if (immediateCallback != null) {
                promise.safeCallbackExecutor.execute(immediateCallback, immediateArg);
            }
            return self;
        }
    }

    public static class GetStateFunction extends OneArgFunction {
        @Override
        public LuaValue call(LuaValue self) {
            PromiseLuaTable promise = LuaArgUtils.getSelfFromFunctionArgs(self);
            synchronized (promise) {
                return LuaValue.valueOf(promise.state.text);
            }
        }
    }

    public static class GetResultFunction extends OneArgFunction {
        @Override
        public LuaValue call(LuaValue self) {
            PromiseLuaTable promise = LuaArgUtils.getSelfFromFunctionArgs(self);
            synchronized (promise) {
                return promise.result != null ? promise.result : LuaValue.NIL;
            }
        }
    }

}
