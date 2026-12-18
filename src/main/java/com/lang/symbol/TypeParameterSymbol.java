package com.lang.symbol;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class TypeParameterSymbol extends Symbol {

    private final List<Symbol> bounds = new ArrayList<>();

    public TypeParameterSymbol(String name) { super(name); }

    public void addBound(Symbol symbol) {
        if (symbol != null && !hasBound(symbol.getName()))
            bounds.add(symbol);
    }

    public boolean hasBound(String className) {
        return bounds.stream().anyMatch(bound -> bound.getName().equals(className));
    }

    public Symbol getBound(String className) {
        return bounds.stream().filter(bound -> bound.getName().equals(className))
                .findFirst().orElse(null);
    }

    public List<Symbol> getBounds() { return Collections.unmodifiableList(bounds); }

    public boolean hasBounds() { return !bounds.isEmpty(); }

    public List<ClassSymbol> getBaseBounds() {
        List<ClassSymbol> result = new ArrayList<>();
        for (Symbol bound : bounds) {
            if (bound == null)
                continue;
            if (bound.isClass()) {
                result.add(bound.asClass());
            } else if (bound.isParameterized()) { result.add(bound.asParameterized().getBase()); }
        }
        return Collections.unmodifiableList(result);
    }
}