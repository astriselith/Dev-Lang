package com.lang.symbol;

public class FieldSymbol extends MemberSymbol {

    private Symbol type;

    public FieldSymbol(String name) {
        super(name);
    }

    public void setType(Symbol type) {
        this.type = type;
    }

    public Symbol getType() {
        return type;
    }
}