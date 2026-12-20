package com.lang.interpreter.value;

/** A value represented by the language runtime. */
public interface Value {
    String getTypeName();

    /** Returns the Java representation used at runtime boundaries. */
    Object unwrap();
}
