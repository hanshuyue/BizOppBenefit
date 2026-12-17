package com.example.opportunity;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DatabaseBooleanTest {
    @Test void acceptsBooleanAndNumericFlagsAndRejectsUnknownValues() {
        assertTrue(DatabaseBoolean.isTrue(true));
        assertTrue(DatabaseBoolean.isTrue((byte) 1));
        assertTrue(DatabaseBoolean.isTrue(1));
        assertFalse(DatabaseBoolean.isTrue(false));
        assertFalse(DatabaseBoolean.isTrue(0));
        assertFalse(DatabaseBoolean.isTrue(null));
        assertFalse(DatabaseBoolean.isTrue("true"));
    }
}
