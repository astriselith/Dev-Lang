package com.lang.symbol;

import java.util.ArrayList;
import java.util.List;
import com.lang.ast.Modifier;

public abstract class MemberSymbol extends Symbol {
    private List<Modifier> modifiers;
    private ClassSymbol declaringClass;

    protected MemberSymbol(String name) {
        super(name);
        this.modifiers = new ArrayList<>();
        this.declaringClass = null;
    }

    public void setModifiers(List<Modifier> modifiers) {
        this.modifiers = modifiers;
    }

    public boolean hasModifier(int type) {
        return modifiers != null && modifiers.stream().anyMatch(m -> m.type == type);
    }

    public List<Modifier> getModifiers() {
        return modifiers;
    }

    public void setDeclaringClass(ClassSymbol declaringClass) {
        this.declaringClass = declaringClass;
    }

    public ClassSymbol getDeclaringClass() {
        return declaringClass;
    }

    
}
