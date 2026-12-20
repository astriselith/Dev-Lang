package com.lang.interpreter.value;

/** A boolean value. */
public final class BoolValue implements Value {
    private final boolean value;

    public BoolValue(boolean value) { this.value = value; }
    public boolean getValue() { return value; }
    @Override public String getTypeName() { return "BoolValue"; }
    @Override public Boolean unwrap() { return value; }
    @Override public String toString() { return Boolean.toString(value); }
}
