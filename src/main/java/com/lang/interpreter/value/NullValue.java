package com.lang.interpreter.value;

/** The unique null value. */
public final class NullValue implements Value {
    public static final NullValue INSTANCE = new NullValue();

    private NullValue() {}
    @Override public String getTypeName() { return "Null"; }
    @Override public Object unwrap() { return null; }
    @Override public String toString() { return "null"; }
}
