package com.codex.blacklight.military.aircraft;

/** External art envelopes in Minecraft blocks (one block = one metre). No flight/weapon tuning here. */
public enum Airframe {
    F35A("F-35A",15.7,10.7,4.38), A10("A-10C",16.26,17.53,4.47),
    F35C("F-35C",15.7,13.1,4.48), F18E("F/A-18E",18.3,13.7,4.9);
    public final String label;public final double length,span,height;
    Airframe(String label,double length,double span,double height){this.label=label;this.length=length;this.span=span;this.height=height;}
    public static Airframe of(boolean fighter,boolean naval){return naval?(fighter?F35C:F18E):(fighter?F35A:A10);}
}
