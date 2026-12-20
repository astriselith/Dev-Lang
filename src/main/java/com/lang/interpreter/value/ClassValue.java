package com.lang.interpreter.value;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import com.lang.ast.ClassDecl;

/** Runtime metadata and member table for a language class. */
public final class ClassValue implements Value {
    private final ClassDecl declaration;
    private final String name;
    private final Map<String, FieldValue> fields = new LinkedHashMap<>();
    private final Map<String, MethodValue> methods = new LinkedHashMap<>();
    private final Map<String, OperatorValue> operators = new LinkedHashMap<>();

    public ClassValue(ClassDecl declaration) {
        this.declaration = Objects.requireNonNull(declaration, "declaration");
        this.name = Objects.requireNonNull(declaration.name.source, "class name");
    }
    public ClassDecl getDeclaration() { return declaration; }
    public String getName() { return name; }
    public void addField(FieldValue field) { fields.put(field.getName(), Objects.requireNonNull(field)); }
    public void addMethod(MethodValue method) { methods.put(method.getName(), Objects.requireNonNull(method)); }
    public void addOperator(OperatorValue operator) {
        Objects.requireNonNull(operator);
        operators.put(operator.getFixity() + ":" + operator.getSymbol(), operator);
    }
    public FieldValue getField(String name) { return fields.get(name); }
    public MethodValue getMethod(String name) { return methods.get(name); }
    public OperatorValue getOperator(int fixity, String symbol) { return operators.get(fixity + ":" + symbol); }
    public Collection<FieldValue> getFields() { return java.util.List.copyOf(fields.values()); }
    public Collection<MethodValue> getMethods() { return java.util.List.copyOf(methods.values()); }
    public Collection<OperatorValue> getOperators() { return java.util.List.copyOf(operators.values()); }
    @Override public String getTypeName() { return "ClassValue"; }
    @Override public Object unwrap() { return this; }
    @Override public String toString() { return "class " + name; }
}
