package com.lang.ast;

import com.lang.util.Position;

public class AssignExpr extends Expr {
    public Expr target;
    public Expr value;


    public AssignExpr(Expr target, Expr value, Position position) {
        super(position);
        this.target = target;
        this.value = value;
    }

    @Override
    public <T> T accept(ExprVisitor<T> visitor) {
       return visitor.visitAssignExpr(this);
    }

}
