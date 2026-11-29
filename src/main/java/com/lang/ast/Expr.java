package com.lang.ast;

import com.lang.util.Position;

public abstract class Expr extends Node {

    public Expr() {
    }

    public Expr(Position position) {
        super(position);
    }

    public abstract <T> T accept(ExprVisitor<T> visitor);
}