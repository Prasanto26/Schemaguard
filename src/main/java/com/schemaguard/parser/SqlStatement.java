package com.schemaguard.parser;

import net.sf.jsqlparser.statement.Statement;

/**
 * One SQL statement: its text (comments removed) and its syntax tree.
 * The tree is null when JSqlParser cannot parse the statement.
 */
public record SqlStatement(String sql, Statement ast) {
}