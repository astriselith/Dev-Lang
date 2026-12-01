package com.lang.ast;

import com.lang.util.Position;

public class ContinueStmt extends Stmt {

    public ContinueStmt() {}

    public ContinueStmt(Position position) { super(position); }

    @Override
    public <T> T accept(StmtVisitor<T> visitor) { return visitor.visitContinueStmt(this); }

}