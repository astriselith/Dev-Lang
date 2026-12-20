package com.lang.interpreter.value;

import java.util.Objects;
import com.lang.ast.FieldDecl;

public final class FieldValue implements Value {
    private final FieldDecl declaration;
    private final ReferenceValue reference;

    public FieldValue(FieldDecl declaration) { this(declaration, NullValue.INSTANCE); }
    public FieldValue(FieldDecl declaration, Value initialValue) {
        this.declaration = Objects.requireNonNull(declaration);
        this.reference = new ReferenceValue(Objects.requireNonNull(initialValue));
    }
    public FieldDecl getDeclaration() { return declaration; }
    public String getName() { return declaration.name.source; }
    public Value getValue() {
        Object value = reference.get();
        if (value instanceof Value runtimeValue) return runtimeValue;
        throw new IllegalStateException("Field storage does not contain a runtime Value");
    }
    public void setValue(Value value) { reference.set(Objects.requireNonNull(value)); }
    public ReferenceValue getReference() { return reference; }
    @Override public String getTypeName() { return "FieldValue"; }
    @Override public Object unwrap() { return getValue().unwrap(); }
    @Override public String toString() { return getName() + " = " + getValue(); }
}
