package com.lang.symbol;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ClassSymbol extends CallableSymbol {

    private final List<SuperSymbol> supers = new ArrayList<>();
    private final List<FieldSymbol> declaredFields = new ArrayList<>();

    private final List<MethodSymbol> declaredMethods = new ArrayList<>();
    private final List<OperatorSymbol> declaredOperators = new ArrayList<>();

    public ClassSymbol(String name) {
        super(name);
    }

    public void addSuper(SuperSymbol symbol) {
        if (symbol == null)
            return;
        if (getSuper(symbol.getName()) == null)
            supers.add(symbol);
    }

    public void setSupers(List<SuperSymbol> supers) {
        this.supers.clear();
        if (supers != null) {
            for (SuperSymbol symbol : supers)
                addSuper(symbol);
        }
    }

    public boolean hasSuper(String className) {
        return getSuper(className) != null;
    }

    public SuperSymbol getSuper(String className) {
        return supers.stream().filter(sup -> sup.getName().equals(className))
                .findFirst().orElse(null);
    }

    public List<SuperSymbol> getSupers() {
        return Collections.unmodifiableList(supers);
    }

    public boolean hasSupers() {
        return !supers.isEmpty();
    }

    public List<ClassSymbol> getBaseSupers() {
        List<ClassSymbol> result = new ArrayList<>();
        for (SuperSymbol sup : supers) {
            Symbol base = sup.getType();
            if (base == null)
                continue;
            if (base.isClass()) {
                result.add(base.asClass());
            } else if (base.isParameterized()) {
                result.add(base.asParameterized().getBase());
            }
        }
        return Collections.unmodifiableList(result);
    }

    public void addDeclaredField(FieldSymbol fld) {
        if (fld != null)
            declaredFields.add(fld);
    }

    public List<FieldSymbol> getDeclaredFields() {
        return Collections.unmodifiableList(declaredFields);
    }

    public void addDeclaredMethod(MethodSymbol mtd) {
        if (mtd != null)
            declaredMethods.add(mtd);
    }

    public List<MethodSymbol> getDeclaredMethods() {
        return Collections.unmodifiableList(declaredMethods);
    }

    public void addDeclaredOperator(OperatorSymbol operator) {
        if (operator != null)
            declaredOperators.add(operator);
    }

    public List<OperatorSymbol> getDeclaredOperators() {
        return Collections.unmodifiableList(declaredOperators);
    }
}