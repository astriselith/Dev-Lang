package com.lang.interpreter.value;
public final class OutputStreamValue implements Value {
 public void write(String value) { System.out.print(value); }
 public void flush() { System.out.flush(); }
 @Override public String getTypeName() { return "OutputStreamValue"; }
 @Override public Object unwrap() { return this; }
}
