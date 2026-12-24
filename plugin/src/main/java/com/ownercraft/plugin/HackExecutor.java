package com.ownercraft.plugin;

import java.util.List;
import java.util.Map;

/**
 * Runs one menu action. The HTTP layer checks the owner key before it calls this.
 */
public interface HackExecutor {
    List<String> onlinePlayers();

    Result execute(String action, Map<String, Object> params);

    final class Result {
        public final boolean ok;
        public final String message;

        private Result(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }

        public static Result ok(String message) {
            return new Result(true, message);
        }

        public static Result error(String message) {
            return new Result(false, message);
        }
    }
}
