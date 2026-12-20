package com.lang.interpreter.value;
import java.util.List;
import java.util.Objects;
import com.lang.ast.MethodDecl;
public final class MethodValue implements Value {
 @FunctionalInterface public interface Invoker { Value invoke(Value receiver, List<Value> arguments); }
 private final MethodDecl declaration;
 private final Invoker invoker;
 private final Value boundReceiver;
 public MethodValue(MethodDecl declaration, Invoker invoker) { this(declaration, invoker, null); }
 private MethodValue(MethodDecl declaration, Invoker invoker, Value receiver) {
  this.declaration=Objects.requireNonNull(declaration);
  this.invoker=Objects.requireNonNull(invoker);
  this.boundReceiver=receiver;
 }
 public MethodDecl getDeclaration() { return declaration; }
 public String getName() { return declaration.name.source; }
 public MethodValue bind(Value receiver) { return new MethodValue(declaration, invoker, Objects.requireNonNull(receiver)); }
 public Value invoke(Value receiver, List<Value> arguments) {
  Value actual=boundReceiver == null ? receiver : boundReceiver;
  return Objects.requireNonNull(invoker.invoke(actual, List.copyOf(arguments)));
 }
 @Override public String getTypeName() { return "MethodValue"; }
 @Override public Object unwrap() { return this; }
 @Override public String toString() { return "method " + getName(); }
}
