package com.codex.blacklight.city;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Fictional walkable rooms fitted to the existing block art. All stair flights ascend north. */
final class HarborInteriors {
    static int refit(net.minecraft.server.level.ServerLevel level,net.minecraft.core.BlockPos center){
        if(level.dimension()!=CityTravel.CITY||!CitySystem.futian(level))return 0;
        int changed=0;
        for(int x=center.getX()-16;x<=center.getX()+16;x++)for(int z=center.getZ()-16;z<=center.getZ()+16;z++){
            boolean carrier=x<530,escort=x>=530&&x<550;
            if(!HarborLayout.bounds(x,z)||carrier&&(HarborCondition.launched(level)||HarborCondition.unavailable(level,false))
                    ||escort&&HarborCondition.unavailable(level,true)||!level.isPositionEntityTicking(new net.minecraft.core.BlockPos(x,75,z)))continue;
            for(int y=61;y<=103;y++){
                if(material(x,y,z)==null)continue;
                var old=HarborLayout.exterior(x,y,z);
                if(old==null||old==Blocks.WATER)continue;
                var pos=new net.minecraft.core.BlockPos(x,y,z);
                var next=HarborLayout.state(x,y,z);
                if(next==null||next.is(old)||!level.getBlockState(pos).equals(old.defaultBlockState())||level.getBlockEntity(pos)!=null)continue;
                if(level.setBlock(pos,next,2|16))changed++;
            }
        }
        return changed;
    }
    /** Pure geometric check for CVN-78 lower functional decks (Hangar/Medical/Magazine Deck 2 & Engineering/DC Deck 3). */
    static boolean inLowerDeck(int wx,int y,int wz){
        int x=wx-HarborLayout.WEST,z=wz-HarborLayout.NORTH;
        return (x>=33&&x<=53&&z>=60&&z<=270&&y>=69&&y<=75)||(x>=35&&x<=51&&z>=90&&z<=230&&y>=63&&y<=68);
    }
    static Block material(int wx,int y,int wz){
        int x=wx-HarborLayout.WEST,z=wz-HarborLayout.NORTH;
        if(x>=31&&x<=55&&z>=33&&z<=307&&y>=76&&y<=83){
            // Vertical ladder access shafts linking Deck 1 accommodation down to Hangar (Deck 2) and Engineering (Deck 3)
            // placed strictly outside HarborWalkGameTest corridor (z=120..155), with solid z+1 backing columns.
            if(x==43&&(z==108||z==180)&&y>=76&&y<=80)return Blocks.LADDER;
            if(x==43&&(z==109||z==181)&&y>=76&&y<=80)return Blocks.SMOOTH_STONE;
            return accommodation(x-43,y-77,z,120,11);
        }
        if(x>=33&&x<=53&&z>=60&&z<=270&&y>=69&&y<=75)
            return fordDeck2(x-43,y-69,z);
        if(x>=35&&x<=51&&z>=90&&z<=230&&y>=63&&y<=68)
            return fordDeck3(x-43,y-63,z);
        if(x>=61&&x<=71&&z>=238&&z<=275&&y>=84&&y<=101)
            return fordIslandInterior(x,y-83,z);
        int ex=wx-540,ez=z-105;
        if(ex>=-8&&ex<=7&&ez>=26&&ez<=141&&y>=61&&y<=68)
            return escortDeck(ex,y-62,ez);
        if(Math.abs(ex)<=4&&ez>=43&&ez<=98&&y>=69&&y<=75)
            return tower(ex,y-68,ez-43,52,3);
        int ax=wx-HarborLayout.AIRPORT.getX(),az=wz-HarborLayout.AIRPORT.getZ();
        if(ax>=45&&ax<=53&&az>=44&&az<=52&&y>=64&&y<=84)
            return tower(ax-49,y-63,az-44,8,3);
        if(ax>=43&&ax<=58&&az>=90&&az<=125&&y>=64&&y<=69){
            if(y==69&&az%8==0&&(ax==45||ax==57))return Blocks.SEA_LANTERN;
            if(y==64&&az==122&&ax>=44&&ax<=47)return ax==45?Blocks.CRAFTING_TABLE:Blocks.BARREL;
        }
        return null;
    }
    /** CVN-78 Deck 2: Forward Magazine (z=60..95), Medical Sickbay (96..126), Wide Hangar & Elevator (127..270). */
    private static Block fordDeck2(int x,int h,int z){
        if(x==0&&(z==108||z==180)&&h>=0&&h<=6)return Blocks.LADDER;
        if(x==0&&(z==109||z==181)&&h>=0&&h<=6)return Blocks.SMOOTH_STONE;
        if(h==0)return (Math.abs(x)==6&&z%16==0)?Blocks.SEA_LANTERN:Blocks.POLISHED_ANDESITE;
        if(h==6)return (x==0&&z%14==0)?Blocks.SEA_LANTERN:Blocks.LIGHT_GRAY_CONCRETE;
        if(Math.abs(x)==10||z==60||z==270)return Blocks.LIGHT_GRAY_CONCRETE;
        // Watertight bulkheads with central 3-wide doors between Magazine / Medical / Hangar.
        if((z==95||z==126)&&Math.abs(x)>1)return z==95?Blocks.IRON_BLOCK:Blocks.WHITE_CONCRETE;
        if(h==1){
            if(z<95&&Math.abs(x)==8&&z%4==0)return Blocks.BARREL; // Magazine ordnance lockers
            if(z>95&&z<126&&Math.abs(x)==8){
                if(z%6==0)return Blocks.BREWING_STAND;
                if(z%6==3)return Blocks.BARREL;
            }
            if(z>126&&Math.abs(x)==9&&z%18==0)return Blocks.SMITHING_TABLE; // Hangar repair stations
            if(z>126&&Math.abs(x)==9&&z%18==2)return Blocks.ANVIL;
            if(z>=148&&z<=156&&Math.abs(x)==7)return Blocks.YELLOW_TERRACOTTA; // Elevator safety coaming
        }
        return Blocks.AIR;
    }
    /** CVN-78 Deck 3: Engineering / Turbines & Damage-Control Center (y=63..68). */
    private static Block fordDeck3(int x,int h,int z){
        if(x==0&&(z==108||z==180)&&h>=1&&h<=5)return Blocks.LADDER;
        if(x==0&&(z==109||z==181)&&h>=1&&h<=5)return Blocks.SMOOTH_STONE;
        if(h==0)return Blocks.DEEPSLATE_TILES;
        if(h==5)return (x==0&&z%12==0)?Blocks.SEA_LANTERN:Blocks.SMOOTH_STONE;
        if(Math.abs(x)==8||z==90||z==230)return Blocks.IRON_BLOCK;
        if((z==135||z==185)&&Math.abs(x)>1)return Blocks.SMOOTH_STONE;
        if(h==1){
            if(z>=140&&z<=180&&Math.abs(x)==6&&z%6==0)return Blocks.BLAST_FURNACE; // Propulsion turbines
            if(z>=140&&z<=180&&Math.abs(x)==5&&z%6==0)return Blocks.COPPER_BLOCK;
            if(z>185&&Math.abs(x)==6){
                if(z%5==0)return Blocks.CAULDRON; // Damage-control water tanks
                if(z%5==2)return Blocks.BARREL; // DC plank & bucket lockers
            }
        }
        return Blocks.AIR;
    }
    /** DDG-79 deck keeping HarborWalkGameTest (ez=26..48) 100% preserved while specializing aft bays (ez>=54). */
    private static Block escortDeck(int ex,int h,int ez){
        if(ez<54)return accommodation(ex,h,ez,30,7);
        Block base=accommodation(ex,h,ez,30,7);
        if(h==1&&Math.abs(ex)==6){
            if(ez>=58&&ez<=76&&ez%6==0)return Blocks.BREWING_STAND; // Sickbay
            if(ez>=82&&ez<=106&&ez%5==0)return Blocks.BLAST_FURNACE; // Gas turbines
            if(ez>=112&&ez<=134&&ez%4==0)return ez%8==0?Blocks.CAULDRON:Blocks.BARREL; // Damage-control & magazine
        }
        return base;
    }
    private static Block accommodation(int x,int h,int z,int hatch,int width){
        // A two-wide stair with three blocks of headroom at each tread.
        if(x>=0&&x<=1&&z>=hatch&&z<=hatch+6){
            int tread=6-(z-hatch);
            if(h==tread)return Blocks.STONE_BRICK_STAIRS;
            if(h>tread)return Blocks.AIR;
        }
        if(Math.abs(x)>width||h<0||h>4)return null;
        int bay=Math.floorMod(z,18);
        if(h==0)return Math.abs(x)==4&&bay==9?Blocks.SEA_LANTERN:Blocks.SMOOTH_STONE;
        if(h==4)return bay==8&&x==0?Blocks.SEA_LANTERN:Blocks.LIGHT_GRAY_CONCRETE;
        if(Math.abs(x)<3)return Blocks.AIR;
        if(bay==0||Math.abs(x)==width)return Blocks.LIGHT_GRAY_CONCRETE;
        if(Math.abs(x)==3&&(bay<7||bay>9))return Blocks.LIGHT_GRAY_CONCRETE;
        if(Math.abs(x)==width-1&&bay>=4&&bay<=12&&h==1){
            int use=Math.floorMod(z/18+(x<0?1:0),4);
            return switch(use){
                case 0 -> bay==5||bay==6||bay==10||bay==11?Blocks.BLUE_BED:bay==8?Blocks.BARREL:Blocks.AIR;
                case 1 -> bay==7?Blocks.SMOKER:bay==9?Blocks.CAULDRON:Blocks.BIRCH_PLANKS;
                case 2 -> bay%3==0?Blocks.CRAFTING_TABLE:Blocks.SMOOTH_STONE;
                default -> bay%2==0?Blocks.BARREL:Blocks.AIR;
            };
        }
        return Blocks.AIR;
    }
    /** Pure headless-testable envelope check for the tapered far-aft Ford stealth island interior (never erases exterior shell). */
    static boolean isFordIslandInteriorCell(int x,int h,int z){
        int mid=66;
        if(h<1||h>18||z<238||z>275)return false;
        if(Math.abs(x-mid)<=1&&z>=238&&z<=241&&h<=3)return true;
        int half=h<=9?5:h<=14?4:3;
        int fore=h<=9?238:h<=14?241:245;
        int aft=h<=9?276:h<=14?272:267;
        if(z<=fore||z>=aft)return false;
        int bevel=Math.max(0,2-Math.min(z-fore,aft-z));
        int radius=half-bevel;
        return radius>=2&&Math.abs(x-mid)<=radius-1;
    }
    /** Tapered walkable interior fitted strictly inside CVN-78's far-aft stealth pyramid (preserves all walls, radar faces & glass). */
    private static Block fordIslandInterior(int x,int h,int z){
        int mid=66;
        if(!isFordIslandInteriorCell(x,h,z))return null;
        if(Math.abs(x-mid)<=1&&z>=238&&z<=241&&h<=3)return Blocks.AIR;
        if(x==mid&&z==248)return Blocks.LADDER;
        if(x==mid&&z==249)return Blocks.SMOOTH_STONE;
        if(h%5==0)return (x==mid-1&&z==250)?Blocks.SEA_LANTERN:Blocks.SMOOTH_STONE;
        if(h%5==1&&z==252&&Math.abs(x-mid)==1)return x<mid?Blocks.CARTOGRAPHY_TABLE:Blocks.BOOKSHELF;
        return Blocks.AIR;
    }
    private static Block tower(int x,int h,int z,int length,int radius){
        if(Math.abs(x)<=1&&z>=0&&z<=2&&h<=3)return Blocks.AIR;
        if(z<1||z>=length||Math.abs(x)>radius)return null;
        if(x==0&&z==4)return Blocks.LADDER;
        if(x==0&&z==5)return Blocks.SMOOTH_STONE;
        if(h%5==0)return x==-2&&z==4?Blocks.SEA_LANTERN:Blocks.SMOOTH_STONE;
        if(Math.abs(x)==radius-1&&z==6&&h%5==1)
            return x<0?Blocks.CARTOGRAPHY_TABLE:Blocks.BOOKSHELF;
        return Blocks.AIR;
    }
}
