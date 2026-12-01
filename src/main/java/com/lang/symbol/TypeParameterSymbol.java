package com.lang.symbol;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class TypeParameterSymbol extends Symbol {

    private final Map<String, Symbol> bounds = new LinkedHashMap<>();

    public TypeParameterSymbol(String name) { super(name); }

    public void addBound(Symbol symbol) { this.bounds.put(symbol.getName(), symbol); }

    public boolean hasBound(String className) { return this.bounds.containsKey(className); }

    public Symbol getBound(String className) { return this.bounds.get(className); }

    public Map<String, Symbol> getBounds() { return Collections.unmodifiableMap(bounds); }

    public boolean hasBounds() { return !bounds.isEmpty(); }

    public List<ClassSymbol> getBaseBounds() {
        List<ClassSymbol> result = new ArrayList<>();
        for (Symbol bound : bounds.values()) {
            if (bound == null)
                continue;
            if (bound.isClass()) {
                result.add(bound.asClass());
            } else if (bound.isParameterized()) { result.add(bound.asParameterized().getBase()); }
        }
        return Collections.unmodifiableList(result);
    }
}