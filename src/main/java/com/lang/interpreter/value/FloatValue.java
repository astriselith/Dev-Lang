package com.lang.interpreter.value;

/** A floating-point value. */
public final class FloatValue implements Value {
    private final double value;

    public FloatValue(double value) { this.value = value; }
    public double getValue() { return value; }
    @Override public String getTypeName() { return "FloatValue"; }
    @Override public Double unwrap() { return value; }
    @Override public String toString() { return Double.toString(value); }
}
