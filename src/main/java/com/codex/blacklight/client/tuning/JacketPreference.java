package com.codex.blacklight.client.tuning;

import java.util.Properties;

/** Saved separately from gameplay. The full-body option never has a public id. */
public record JacketPreference(int outfit, boolean share, boolean showOthers) {
    public static final JacketPreference DEFAULT=new JacketPreference(0,false,true);
    public JacketPreference {
        if(outfit<0 || outfit>5)outfit=0;
    }
    public static JacketPreference read(Properties values){
        String key=values.getProperty("outfit");
        if(key==null)key=Boolean.parseBoolean(values.getProperty("mercer"))?"3":values.getProperty("jacket","0");
        int outfit=switch(key){case "1"->1;case "2"->2;case "3"->3;case "4"->4;case "5"->5;default->0;};
        return new JacketPreference(outfit,Boolean.parseBoolean(values.getProperty("shareJacket")),
                Boolean.parseBoolean(values.getProperty("showJackets","true")));
    }
    public void write(Properties values){
        values.setProperty("outfit",Integer.toString(outfit));
        values.setProperty("mercer",Boolean.toString(outfit==3));
        values.setProperty("jacket",Integer.toString(outfit>=3?0:outfit));
        values.setProperty("shareJacket",Boolean.toString(share));
        values.setProperty("showJackets",Boolean.toString(showOthers));
    }
    /** 4 and 5 use the same jacket cuts with matching jeans and boots. */
    public static int jacketCut(int outfit){
        return switch(outfit){case 1,4->1;case 2,5->2;default->0;};
    }
    public int publicChoice(){return share && (outfit==1 || outfit==2)?outfit:0;}
    public int remoteChoice(int received){return showOthers && (received==1 || received==2)?received:0;}
}
