package com.lang.symbol;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public class SymbolResult {
    private final Symbol raw;
    private final Symbol type;
    private final Map<String, Symbol> substitutions;
    private final boolean nullable;

    public SymbolResult(Symbol raw, Symbol type, Map<String, Symbol> substitutions) {
        this(raw, type, substitutions, true);
    }

    public SymbolResult(
            Symbol raw, Symbol type, Map<String, Symbol> substitutions, boolean nullable) {
        this.raw = raw;
        this.type = type;
        this.substitutions = substitutions != null
                ? Collections.unmodifiableMap(new LinkedHashMap<>(substitutions))
                : Collections.emptyMap();
        this.nullable = nullable;
    }

    public Symbol getRaw() {
        return raw;
    }

    public Symbol getType() {
        return type;
    }

    public Map<String, Symbol> getSubstitutions() {
        return substitutions;
    }

    public boolean isNullable() {
        return nullable;
    }

    public static SymbolResult of(SymbolResult other) {
        return new SymbolResult(other.raw, other.type, other.substitutions, other.nullable);
    }

    public static SymbolResult of(Symbol raw, Symbol type) {
        return new SymbolResult(raw, type, Map.of());
    }

    public static SymbolResult of(
            Symbol raw, Symbol type, Map<String, Symbol> substitutions) {
        return new SymbolResult(raw, type, substitutions);
    }

    public static SymbolResult of(
            Symbol raw, Symbol type, Map<String, Symbol> substitutions, boolean nullable) {
        return new SymbolResult(raw, type, substitutions, nullable);
    }

}
