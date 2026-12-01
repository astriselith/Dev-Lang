package com.lang.symbol;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ClassSymbol extends CallableSymbol {

    private final Map<String, SuperSymbol> supers = new LinkedHashMap<>();
    private final List<FieldSymbol> declaredFields = new ArrayList<>();

    private final List<MethodSymbol> declaredMethods = new ArrayList<>();
    private final List<OperatorSymbol> declaredOperators = new ArrayList<>();

    public ClassSymbol(String name) { super(name); }

    public void addSuper(SuperSymbol symbol) { this.supers.put(symbol.getName(), symbol); }

    public void setSupers(Map<String, SuperSymbol> supers) {
        this.supers.clear();
        if (supers != null)
            this.supers.putAll(supers);
    }

    public boolean hasSuper(String className) { return this.supers.containsKey(className); }

    public SuperSymbol getSuper(String className) { return this.supers.get(className); }

    public Map<String, SuperSymbol> getSupers() { return Collections.unmodifiableMap(supers); }

    public boolean hasSupers() { return !supers.isEmpty(); }

    public List<ClassSymbol> getBaseSupers() {
        List<ClassSymbol> result = new ArrayList<>();
        for (SuperSymbol sup : supers.values()) {
            Symbol base = sup.getType();
            if (base == null)
                continue;
            if (base.isClass()) {
                result.add(base.asClass());
            } else if (base.isParameterized()) { result.add(base.asParameterized().getBase()); }
        }
        return Collections.unmodifiableList(result);
    }

    public void addDeclaredField(FieldSymbol fld) { if (fld != null) declaredFields.add(fld); }

    public List<FieldSymbol> getDeclaredFields() { return Collections.unmodifiableList(declaredFields); }

    public void addDeclaredMethod(MethodSymbol mtd) { if (mtd != null) declaredMethods.add(mtd); }

    public List<MethodSymbol> getDeclaredMethods() { return Collections.unmodifiableList(declaredMethods); }

    public void addDeclaredOperator(OperatorSymbol operator) { if (operator != null) declaredOperators.add(operator); }

    public List<OperatorSymbol> getDeclaredOperators() { return Collections.unmodifiableList(declaredOperators); }
}