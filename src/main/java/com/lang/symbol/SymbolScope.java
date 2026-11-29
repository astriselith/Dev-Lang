package com.lang.symbol;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class SymbolScope {
    private final SymbolScope parent;
    private final Map<String, Symbol> locals;
    private final String name;

    public SymbolScope(String name) {
        this(name, null);
    }

    public SymbolScope(String name, SymbolScope parent) {
        this.name = name;
        this.parent = parent;
        this.locals = new LinkedHashMap<>();
    }

    public String getName() {
        return name;
    }

    public SymbolScope getParent() {
        return parent;
    }

    public void putLocal(String name, Symbol symbol) {
        locals.put(name, symbol);
    }

    public Symbol getLocal(String name) {
        return locals.get(name);
    }

    public boolean hasLocal(String name) {
        return locals.containsKey(name);
    }

    public Symbol resolveLocal(String name) {
        Symbol symbol = locals.get(name);
        if (symbol != null) {
            return symbol;
        }
        if (parent != null) {
            return parent.resolveLocal(name);
        }
        return null;
    }

    public Symbol resolve(String name) {
        Symbol symbol = locals.get(name);
        if (symbol != null) {
            return symbol;
        }
        if (parent != null) {
            return parent.resolve(name);
        }
        return null;
    }

    public Map<String, Symbol> getLocals() {
        return new LinkedHashMap<>(locals);
    }

    public SymbolScope child(String name) {
        return new SymbolScope(name, this);
    }

    public SymbolScope shallowCopy() {
        List<SymbolScope> chain = new ArrayList<>();
        for (SymbolScope current = this; current != null; current = current.parent) {
            chain.add(current);
        }

        Set<String> shadowed = new LinkedHashSet<>();
        int size = chain.size();
        List<Map<String, Symbol>> keptPerLevel = new ArrayList<>(size);

        for (int i = 0; i < size; i++) {
            SymbolScope level = chain.get(i);
            Map<String, Symbol> kept = new LinkedHashMap<>();
            for (Map.Entry<String, Symbol> entry : level.locals.entrySet()) {
                if (!shadowed.contains(entry.getKey())) {
                    kept.put(entry.getKey(), entry.getValue());
                }
            }
            keptPerLevel.add(kept);
            shadowed.addAll(level.locals.keySet());
        }

        SymbolScope parentCopy = null;
        SymbolScope result = null;
        for (int i = size - 1; i >= 0; i--) {
            SymbolScope original = chain.get(i);
            SymbolScope copy = new SymbolScope(original.name, parentCopy);
            copy.locals.putAll(keptPerLevel.get(i));
            parentCopy = copy;
            if (i == 0) {
                result = copy;
            }
        }
        return result;
    }

    public SymbolScope copy() {
        SymbolScope copy = new SymbolScope(this.name, this.parent);
        copy.locals.putAll(this.locals);

        SymbolScope current = this.parent;
        while (current != null) {
            for (Map.Entry<String, Symbol> entry : current.locals.entrySet()) {
                copy.locals.putIfAbsent(entry.getKey(), entry.getValue());
            }
            current = current.parent;
        }
        return copy;
    }

    public SymbolScope deepCopy() {
        List<SymbolScope> chain = new ArrayList<>();
        for (SymbolScope current = this; current != null; current = current.parent) {
            chain.add(current);
        }

        SymbolScope parentCopy = null;
        SymbolScope result = null;
        for (int i = chain.size() - 1; i >= 0; i--) {
            SymbolScope original = chain.get(i);
            SymbolScope copy = new SymbolScope(original.name, parentCopy);
            copy.locals.putAll(original.locals);
            parentCopy = copy;
            if (i == 0) {
                result = copy;
            }
        }
        return result;
    }

    public Set<String> visibleNames() {
        Set<String> names = new LinkedHashSet<>();
        SymbolScope current = this;
        while (current != null) {
            names.addAll(current.locals.keySet());
            current = current.parent;
        }
        return names;
    }

    @Override
    public String toString() {
        return "Scope{" + name +
                ", locals=" + locals.keySet() +
                "}";
    }
}