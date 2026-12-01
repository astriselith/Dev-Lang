package com.lang.ast;

import com.lang.util.Position;

public class BreakStmt extends Stmt {

    public BreakStmt() {}

    public BreakStmt(Position position) { super(position); }

    @Override
    public <T> T accept(StmtVisitor<T> visitor) { return visitor.visitBreakStmt(this); }

}