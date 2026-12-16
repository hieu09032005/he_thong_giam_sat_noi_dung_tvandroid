package com.tvmonitoring.backend.service;

import java.sql.SQLException;

final class DatabaseConstraints {
    private DatabaseConstraints() {}

    static boolean duplicate(Throwable failure, String constraint) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getErrorCode() == 1062 &&
                    sql.getMessage() != null && sql.getMessage().contains(constraint)) {
                return true;
            }
        }
        return false;
    }
}
