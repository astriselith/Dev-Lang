package com.lang.symbol;

public class ParameterSymbol extends Symbol {

    private Symbol type;

    public ParameterSymbol(String name) { super(name); }

    public void setType(Symbol type) { this.type = type; }

    public Symbol getType() { return type; }

}