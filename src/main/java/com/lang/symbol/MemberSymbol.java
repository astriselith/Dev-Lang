package com.lang.symbol;

import java.util.ArrayList;
import java.util.List;
import com.lang.ast.Modifier;

public abstract class MemberSymbol extends Symbol {
    private final List<Modifier> modifiers = new ArrayList<>();
    private ClassSymbol declaringClass = null;

    protected MemberSymbol(String name) { super(name); }

    public void setModifiers(List<Modifier> mdfs) { if (mdfs != null) { for (Modifier mdf : mdfs) modifiers.add(mdf); } }

    public void addModifier(Modifier mdf) { if (mdf != null) modifiers.add(mdf); }

    public boolean hasModifier(int type) { return modifiers != null && modifiers.stream().anyMatch(m -> m.type == type); }

    public boolean isPublic() { return !hasModifier(Modifier.PRIVATE); }

    public boolean isNonnull() { return hasModifier(Modifier.NONNULL); }

    public boolean isNullable() { return !isNonnull(); }

    public List<Modifier> getModifiers() { return modifiers; }

    public void setDeclaringClass(ClassSymbol declaringClass) { this.declaringClass = declaringClass; }

    public ClassSymbol getDeclaringClass() { return declaringClass; }

}
