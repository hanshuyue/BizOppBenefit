package com.example.opportunity;

/** Normalize JDBC boolean values returned by supported database drivers. */
final class DatabaseBoolean {
    private DatabaseBoolean() {}
    static boolean isTrue(Object value) {
        if (value instanceof Boolean flag) return flag;
        if (value instanceof Number number) return number.doubleValue() == 1.0;
        return false;
    }
}

