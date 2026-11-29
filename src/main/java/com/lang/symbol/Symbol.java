package com.lang.symbol;

import com.lang.ast.Node;

public abstract class Symbol {

    public Node node;

    private final String name;

    public final int declarationOrder;
    private static int globalCounter = 0;

    protected Symbol(String name) {
        this.name = name;
        this.declarationOrder = ++globalCounter;
    }

    public String getName() {
        return name;
    }

    public boolean isClass()              { return this instanceof ClassSymbol; }
    public boolean isSuper()              { return this instanceof SuperSymbol; }
    public boolean isMember()             { return this instanceof MemberSymbol; }
    public boolean isCallable()           { return this instanceof CallableSymbol; }
    public boolean isMethod()                { return this instanceof MethodSymbol; }
    public boolean isOperator()           { return this instanceof OperatorSymbol; }
    public boolean isParameter()              { return this instanceof ParameterSymbol; }
    public boolean isField()                { return this instanceof FieldSymbol; }
    public boolean isTypeParameter()          { return this instanceof TypeParameterSymbol; }
    public boolean isParameterized() { return this instanceof ParameterizedSymbol; }

    public ClassSymbol asClass()                          { return isClass() ? (ClassSymbol) this : null; }
    public SuperSymbol asSuper()                          { return isSuper() ? (SuperSymbol) this : null; }
    public MemberSymbol asMember()                        { return isMember() ? (MemberSymbol) this : null; }
    public CallableSymbol asCallable()                    { return isCallable() ? (CallableSymbol) this : null; }
    public MethodSymbol asMethod()                              { return isMethod() ? (MethodSymbol) this : null; }
    public OperatorSymbol asOperator()                    { return isOperator() ? (OperatorSymbol) this : null; }
    public ParameterSymbol asParameter()                          { return isParameter() ? (ParameterSymbol) this : null; }
    public FieldSymbol asField()                              { return isField() ? (FieldSymbol) this : null; }
    public TypeParameterSymbol asTypeParameter()                  { return isTypeParameter() ? (TypeParameterSymbol) this : null; }
    public ParameterizedSymbol asParameterized(){ return isParameterized() ? (ParameterizedSymbol) this : null; }

    public static void resetCounter() {
        globalCounter = 0;
    }

    @Override
    public String toString() {
        return name;
    }
}