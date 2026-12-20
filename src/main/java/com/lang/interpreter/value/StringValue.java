package com.lang.interpreter.value;

import java.util.Objects;

/** A string value. */
public final class StringValue implements Value {
    private final String value;

    public StringValue(java.lang.String value) { this.value = Objects.requireNonNull(value, "value"); }
    public String getValue() { return value; }
    @Override public String getTypeName() { return "StringValue"; }
    @Override public String unwrap() { return value; }
    @Override public String toString() { return value; }
}
