package com.lang.interpreter.value;
import java.util.List;
import java.util.Objects;
import com.lang.ast.OperatorDecl;
public final class OperatorValue implements Value {
 @FunctionalInterface public interface Invoker { Value invoke(List<Value> operands); }
 private final OperatorDecl declaration;
 private final Invoker invoker;
 public OperatorValue(OperatorDecl declaration, Invoker invoker) { this.declaration=Objects.requireNonNull(declaration); this.invoker=Objects.requireNonNull(invoker); }
 public OperatorDecl getDeclaration() { return declaration; }
 public int getFixity() { return declaration.kind; }
 public String getSymbol() { return declaration.operator.lexeme; }
 public Value invoke(List<Value> operands) { return Objects.requireNonNull(invoker.invoke(List.copyOf(operands))); }
 @Override public String getTypeName() { return "OperatorValue"; }
 @Override public Object unwrap() { return this; }
 @Override public String toString() { return "operator "+getSymbol(); }
}
