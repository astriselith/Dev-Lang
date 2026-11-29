package com.lang.ast;

import java.util.List;

import com.lang.util.Position;

public abstract class CallableDecl extends MemberDecl {

    public Typed type;
    public List<TypeParameterDecl> typeParameters;
    public List<ParameterDecl> parameters;

    protected CallableDecl() {
    }

    protected CallableDecl(List<Modifier> modifiers,
            Identifier name, Typed type,
            List<TypeParameterDecl> typeParameters,
            List<ParameterDecl> parameters,
            Position position) {
        super(modifiers, name, position);
        this.type = type;
        this.typeParameters = typeParameters;
        this.parameters = parameters;
    }

    @Override
    public abstract <T> T accept(DeclVisitor<T> visitor);
}