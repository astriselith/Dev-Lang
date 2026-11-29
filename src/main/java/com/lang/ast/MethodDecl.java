package com.lang.ast;

import java.util.List;
import com.lang.util.Position;

public class MethodDecl extends CallableDecl {

    public BlockStmt body;

    public MethodDecl() {
    }

    public MethodDecl(List<Modifier> modifiers,
                   Identifier name, Typed type,
                   List<TypeParameterDecl> typeParameters,
                   List<ParameterDecl> parameters, BlockStmt body,
                   Position position) {
        super(modifiers, name, type, typeParameters, parameters, position);
        this.body = body;
    }

    @Override
    public <T> T accept(DeclVisitor<T> visitor) {
        return visitor.visitMethodDecl(this);
    }
}