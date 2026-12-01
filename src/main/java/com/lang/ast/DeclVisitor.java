package com.lang.ast;

public interface DeclVisitor<T> {
    T visitClassDecl(ClassDecl decl);

    T visitTypeParameterDecl(TypeParameterDecl decl);

    T visitSuperDecl(SuperDecl decl);

    T visitFieldDecl(FieldDecl decl);

    T visitMethodDecl(MethodDecl decl);

    T visitParameterDecl(ParameterDecl decl);

    T visitOperatorDecl(OperatorDecl decl);
}