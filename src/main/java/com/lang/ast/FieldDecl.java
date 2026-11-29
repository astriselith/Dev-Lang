package com.lang.ast;

import java.util.List;
import com.lang.util.Position;

public class FieldDecl extends MemberDecl {
    public Typed type;           
    public Expr value;

    public FieldDecl() {}

    public FieldDecl(List<Modifier> modifiers,
                   Identifier name, Typed type, Expr value, Position position) {
        super(modifiers, name, position);
        this.type = type;
        this.value = value;
    }

    @Override
    public <T> T accept(DeclVisitor<T> visitor) {
        return visitor.visitFieldDecl(this);
    }
}