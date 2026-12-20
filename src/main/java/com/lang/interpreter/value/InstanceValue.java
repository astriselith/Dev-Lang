package com.lang.interpreter.value;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
public final class InstanceValue implements Value {
 private final ClassValue type;
 private final Map<String,FieldValue> fields=new LinkedHashMap<>();
 public InstanceValue(ClassValue type) { this.type=Objects.requireNonNull(type); }
 public ClassValue getClassValue() { return type; }
 public void addField(FieldValue field) { fields.put(field.getName(), Objects.requireNonNull(field)); }
 public FieldValue getField(String name) { return fields.get(name); }
 public Collection<FieldValue> getFields() { return java.util.List.copyOf(fields.values()); }
 @Override public String getTypeName() { return type.getName(); }
 @Override public Object unwrap() { return this; }
 @Override public String toString() { return type.getName()+" instance"; }
}
