package com.codex.blacklight.config;

/** Local presentation multiplier only. Changing a preset never overwrites the individual sliders. */
public enum CameraPreset {
    OFF(0), LIGHT(.5), STANDARD(1), STRONG(1.25);

    public final double intensity;
    CameraPreset(double intensity){this.intensity=intensity;}
    public CameraPreset next(){return values()[(ordinal()+1)%values().length];}
    public double scale(double preference){
        return Double.isFinite(preference)?Math.max(0,Math.min(1,preference))*intensity:0;
    }
    public boolean active(boolean toggle){return this!=OFF&&toggle;}
    /** Mix in tangent space so high base FOV settings cannot wrap or invert the lens. */
    public static double lens(double base,double effect,double weight){
        if(weight<=0||base==effect||!Double.isFinite(weight)||!Double.isFinite(effect)
                ||!Double.isFinite(base)||base<=0||base>=170)return base;
        double a=Math.tan(Math.toRadians(base)*.5);
        double b=Math.tan(Math.toRadians(Math.max(1,Math.min(160,effect)))*.5);
        return Math.toDegrees(2*Math.atan(Math.max(a*.55,Math.min(a*1.45,a+(b-a)*Math.min(1.25,weight)))));
    }
}
