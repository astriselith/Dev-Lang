package com.lang.interpreter.value;

/** A signed integer value. */
public final class IntValue implements Value {
    private final long value;

    public IntValue(long value) { this.value = value; }
    public long getValue() { return value; }
    @Override public String getTypeName() { return "IntValue"; }
    @Override public Long unwrap() { return value; }
    @Override public String toString() { return Long.toString(value); }
}
