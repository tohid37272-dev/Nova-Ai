package com.nova.ai;

/** Tiny safe calculator: + - * / % parentheses decimals. No eval tricks. */
public class Calc {

    private final String s;
    private int pos;
    private int depth;

    private Calc(String s) { this.s = s; }

    public static double eval(String expr) throws Exception {
        if (expr == null || expr.length() > 200) throw new Exception("bad");
        StringBuilder bn = new StringBuilder();
        for (char c : expr.toCharArray()) {
            int i = "০১২৩৪৫৬৭৮৯".indexOf(c);
            bn.append(i >= 0 ? (char) ('0' + i) : c);
        }
        String clean = bn.toString().replace("×", "*").replace("÷", "/")
                .replace("x", "*").replace("X", "*").replace(",", "").trim();
        if (clean.isEmpty()) throw new Exception("empty");
        Calc c = new Calc(clean);
        double v = c.expr();
        c.skip();
        if (c.pos < c.s.length() || Double.isNaN(v) || Double.isInfinite(v))
            throw new Exception("bad");
        return v;
    }

    public static String pretty(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "হিসাব করা যায় না";
        if (v == Math.floor(v) && Math.abs(v) < 1e15) return String.valueOf((long) v);
        String r = String.format(java.util.Locale.US, "%.6f", v);
        r = r.replaceAll("0+$", "").replaceAll("\\.$", "");
        return r;
    }

    private void skip() { while (pos < s.length() && s.charAt(pos) == ' ') pos++; }

    private boolean eat(char ch) {
        skip();
        if (pos < s.length() && s.charAt(pos) == ch) { pos++; return true; }
        return false;
    }

    private double expr() throws Exception {
        double v = term();
        while (true) {
            if (eat('+')) v += term();
            else if (eat('-')) v -= term();
            else return v;
        }
    }

    private double term() throws Exception {
        double v = factor();
        while (true) {
            if (eat('*')) v *= factor();
            else if (eat('/')) {
                double d = factor();
                if (d == 0) throw new Exception("শূন্য দিয়ে ভাগ করা যায় না");
                v /= d;
            } else if (eat('%')) { double d = factor(); if (d == 0) throw new Exception("শূন্য দিয়ে ভাগ করা যায় না"); v %= d; }
            else return v;
        }
    }

    private double factor() throws Exception {
        if (++depth > 40) throw new Exception("bad");
        try {
        if (eat('+')) return factor();
        if (eat('-')) return -factor();
        skip();
        double v;
        if (eat('(')) {
            v = expr();
            if (!eat(')')) throw new Exception("bad");
        } else {
            int start = pos;
            while (pos < s.length() && (Character.isDigit(s.charAt(pos)) || s.charAt(pos) == '.')) pos++;
            if (start == pos) throw new Exception("bad");
            v = Double.parseDouble(s.substring(start, pos));
        }
        return v;
        } finally { depth--; }
    }
}
