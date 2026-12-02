package com.codex.blacklight.city;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Fictional extension beyond the imported city. */
public final class HarborLayout {
    static final int WEST=384,NORTH=1376,LENGTH=337,BEAM=78,SEA=63,DECK=83;
    static final BlockPos FORD=new BlockPos(WEST,DECK,NORTH),AIRPORT=new BlockPos(640,63,1440);
    static BlockPos post(boolean fleet){return fleet?FORD.offset(53,1,192):AIRPORT.offset(36,1,48);}
    public static BlockPos pad(boolean fleet,int bay){return (fleet?FORD:AIRPORT).offset(fleet?49:12,0,(fleet?150:25)+bay*(fleet?66:46));}
    public static boolean bounds(int x,int z){return x>=320&&x<728&&z>=1280&&z<1810;}
    // Hand-authored planform stations (bow to stern), not a ship plan or an interior model.
    private static final int[][] RIM={{0,32,54},{7,28,60},{27,26,63},{57,24,64},{78,15,64},{98,2,66},{116,0,70},{147,0,73},{164,0,77},{203,7,77},{221,9,75},{251,12,75},{267,17,72},{294,18,69},{326,18,68},{336,22,64}};
    static int rail(int z,int edge){if(z<0||z>=LENGTH)return -1;for(int i=1;i<RIM.length;i++)if(z<=RIM[i][0]){var a=RIM[i-1];var b=RIM[i];return a[edge]+(b[edge]-a[edge])*(z-a[0])/(b[0]-a[0]);}return -1;}
    // Markings are decorative block art. Number stencils are reused on the bow and island sides.
    private static final String[] NUMBER={"11110111","00010101","00100101","00100111","01000101","01000101","01000111"};
    private static boolean number(int col,int row){return row>=0&&row<7&&col>=0&&col<8&&NUMBER[row].charAt(col)=='1';}
    private static Block paint(int x,int z,int port,int star){
        if(x==49&&(z==150||z==216))return Blocks.LODESTONE;if(x==50&&(z==150||z==216))return Blocks.AIR;
        // Bow hull number 78
        if(x>=36&&z>=10&&number((x-36)/2,(z-10)/2))return Blocks.WHITE_CONCRETE;
        // Angled CATOBAR landing runway + 3 AAG arrestor wire tracks
        int lane=13+(z-70)*29/250,u=x-lane;
        if(z>65&&z<326){if(u==0||u==17||u==8&&z%15<9)return Blocks.WHITE_CONCRETE;
            if((u==-2||u==19)&&z%10!=0)return Blocks.YELLOW_TERRACOTTA;
            if(u>0&&u<17&&(z==260||z==270||z==280))return Blocks.POLISHED_DEEPSLATE;}
        // 4 EMALS electromagnetic catapult tracks (2 bow + 2 angled waist)
        if(z>=28&&z<112&&(x==33+(z-28)/28||x==53))return Blocks.SMOOTH_STONE;
        if(z>=124&&z<206&&(x==11+(z-124)/18||x==22+(z-124)/18))return Blocks.SMOOTH_STONE;
        // Ford-class 3 deck-edge aircraft elevators (2 starboard forward of aft island, 1 port aft)
        boolean stbdElev1=z>=92&&z<=118&&x>=star-11&&(z==92||z==118||x==star-11);
        boolean stbdElev2=z>=162&&z<=188&&x>=star-11&&(z==162||z==188||x==star-11);
        boolean portElevAft=z>=248&&z<=274&&x<=port+10&&(z==248||z==274||x==port+10);
        if(stbdElev1||stbdElev2||portElevAft)return Blocks.LIGHT_GRAY_CONCRETE;
        if(x==port||x==star)return Blocks.SMOOTH_STONE;if(x>53&&z>135&&z<293&&z%24==0)return Blocks.YELLOW_TERRACOTTA;
        return Blocks.GRAY_CONCRETE;}
    /** Pure headless-testable footprint check for the redesigned far-aft Ford stealth pyramidal island (z=236..278). */
    static boolean isIslandFootprint(int x,int z,int h){
        int mid=66;
        if(h<=0||h>38||z<236||z>278||x<59||x>74)return false;
        int half=h<=9?5:h<=14?4:h<=20?3:h<=24?2:0;
        int fore=h<=9?238:h<=14?241:h<=20?245:249;
        int aft=h<=9?276:h<=14?272:h<=20?267:263;
        int bevel=Math.max(0,2-Math.min(z-fore,aft-z));
        int radius=half-bevel;
        if(half>0&&radius>=0&&z>=fore&&z<=aft&&Math.abs(x-mid)<=radius)return true;
        if(h>=25&&h<=32&&Math.abs(x-mid)<=Math.max(0,2-(h-25)/3)&&Math.abs(z-255)<=Math.max(0,2-(h-25)/3))return true;
        if(h==29&&Math.abs(x-mid)<=4&&z==255)return true;
        return z==255&&x==mid&&h>=33&&h<=38;
    }
    private static Block island(int x,int z,int h){int mid=66;
        // Authentic USS Gerald R. Ford (CVN-78) compact stealth pyramidal island pushed FAR AFT (z=236..278, ~70%-82% sternward)
        if(h<=0||h>38||z<236||z>278||x<59||x>74)return null;
        // Smooth inward-tapering faceted stealth superstructure (no bloated outward overhangs!)
        int half=h<=9?5:h<=14?4:h<=20?3:h<=24?2:0;
        int fore=h<=9?238:h<=14?241:h<=20?245:249;
        int aft=h<=9?276:h<=14?272:h<=20?267:263;
        int bevel=Math.max(0,2-Math.min(z-fore,aft-z));
        int radius=half-bevel;
        if(half>0&&radius>=0&&z>=fore&&z<=aft&&Math.abs(x-mid)<=radius){
            // Crisp white 78 hull number on lower island sides
            if((x==mid-radius||x==mid+radius)&&h>=2&&h<=8&&number(x<mid?z-253:260-z,8-h))return Blocks.WHITE_CONCRETE;
            // Flat octagonal AN/SPY-3 & AN/SPY-4 Dual Band Phased-Array Radar panels flush on stealth facets
            if(h>=11&&h<=14&&z>=244&&z<=250&&(x==mid-radius||x==mid+radius||z==fore))return Blocks.QUARTZ_BLOCK;
            if(h>=17&&h<=19&&z>=252&&z<=258&&(x==mid-radius||x==mid+radius))return Blocks.WHITE_CONCRETE;
            // Wrap-around dark tinted Navigation Bridge & Primary Flight Control ("Pri-Fly") windows
            if((h==9||h==10||h==15)&&(Math.abs(x-mid)>=radius-1||z<=fore+1||z>=aft-1)&&z%5!=0)return Blocks.CYAN_TERRACOTTA;
            if(h==14||h==20||h==24)return Blocks.SMOOTH_STONE;
            return h<9?Blocks.ANDESITE:Blocks.LIGHT_GRAY_CONCRETE;}
        // Compact integrated enclosed stealth radar mast (Ford signature pyramidal topmast)
        if(h>=25&&h<=32&&Math.abs(x-mid)<=Math.max(0,2-(h-25)/3)&&Math.abs(z-255)<=Math.max(0,2-(h-25)/3))return Blocks.POLISHED_ANDESITE;
        if(h==29&&Math.abs(x-mid)<=4&&z==255)return Blocks.LIGHT_GRAY_CONCRETE;
        if(z==255&&x==mid&&h>=33&&h<=38)return Blocks.IRON_BARS;
        return null;}
    static Block block(int worldX,int y,int worldZ){
        var shell=exterior(worldX,y,worldZ);
        var interior=HarborInteriors.material(worldX,y,worldZ);
        return interior!=null&&(shell!=null&&shell!=Blocks.WATER||worldX>=608)?interior:shell;
    }
    static net.minecraft.world.level.block.state.BlockState state(int x,int y,int z){
        var block=block(x,y,z);
        if(block==null)return null;
        var state=block.defaultBlockState();
        if(block==Blocks.BLUE_BED){
            int bay=Math.floorMod(z-NORTH-(x>=530?105:0),18);
            return state.setValue(net.minecraft.world.level.block.BedBlock.FACING,net.minecraft.core.Direction.SOUTH)
                    .setValue(net.minecraft.world.level.block.BedBlock.PART,bay==6||bay==11?net.minecraft.world.level.block.state.properties.BedPart.HEAD:net.minecraft.world.level.block.state.properties.BedPart.FOOT);
        }
        return state;
    }
    static Block exterior(int worldX,int y,int worldZ){
        int x=worldX-WEST,z=worldZ-NORTH;if(!bounds(worldX,worldZ))return null;
        if(worldX>=608){int ax=worldX-AIRPORT.getX(),az=worldZ-AIRPORT.getZ();if(ax<0||ax>=62||az<0||az>=196)return null;
            if(y==63){if(az==25||az==71||az==117||az==163){if(ax==12)return Blocks.LODESTONE;if(ax==13)return Blocks.AIR;}return ax==2||ax==27||ax==15&&az%16<8?Blocks.WHITE_CONCRETE:Blocks.GRAY_CONCRETE;}
            if(y==62&&ax==12&&(az==25||az==71||az==117||az==163))return Blocks.GREEN_CONCRETE;
            if(ax>=42&&ax<=59&&az>=83&&az<=127&&y>=64&&y<=76&&(y==76||ax==42||ax==59||az==127||az==83&&(ax<46||ax>54||y>71)))return Blocks.LIGHT_GRAY_CONCRETE;
            if(ax>=45&&ax<=53&&az>=44&&az<=52&&y>63&&y<=85)return y==83?Blocks.GRAY_STAINED_GLASS:Blocks.SMOOTH_STONE;
            return null;}
        if(worldX>=530&&worldX<550&&z>=105&&z<260){int dz=z-105,dx=worldX-530,edge=Math.max(y<=SEA?1:0,dz<39?(39-dz)/4:0);
            if(dx>=edge&&dx<=19-edge&&y>=58&&y<=68)return y==68?Blocks.GRAY_CONCRETE:y<SEA?Blocks.RED_TERRACOTTA:Blocks.LIGHT_GRAY_CONCRETE;
            int h=y-68;
            if(h>=1&&h<=11&&dz>=43&&dz<=104){int inset=h<4?2:h<7?3:5;int rake=Math.max(0,4-(dz-43)/3)+Math.max(0,h-6)/2;
                if(dx>=inset+rake&&dx<=19-inset-rake&&dz>=43+Math.max(0,h-4)&&dz<=105-h){if(h==6&&dz<61&&dz%5!=0)return Blocks.CYAN_TERRACOTTA;return h==4||h==7||h==11?Blocks.SMOOTH_STONE:Blocks.LIGHT_GRAY_CONCRETE;}}
            if(h>0&&h<=7&&dz>=106&&dz<127&&dx>=3&&dx<=16){if(h==7)return Blocks.SMOOTH_STONE;
                if(dx==3||dx==16||dz==106||dz==126&&(dx<6||dx>13||h>=6))return h==6?Blocks.GRAY_CONCRETE:Blocks.LIGHT_GRAY_CONCRETE;}
            if(h>=11&&h<=22&&Math.abs(dx-9)<=Math.max(0,2-(h-11)/4)&&Math.abs(dz-64)<=Math.max(0,2-(h-11)/4))return Blocks.POLISHED_ANDESITE;
            if((h==16||h==20)&&Math.abs(dx-9)<=4&&dz==64)return Blocks.IRON_BARS;
            if(h>0&&h<15&&dz>=83&&dz<=86&&dx>=7&&dx<=12)return h>12?Blocks.GRAY_CONCRETE:Blocks.ANDESITE;}
        int port=rail(z,1),star=rail(z,2);
        if(port>=0&&x>=port&&x<=star){
            int mid=43,half=Math.min(20,Math.min((z+3)/2,(LENGTH+74-z)/4)),dy=y-SEA;
            int lf=mid-half,rt=mid+half;
            if(dy<0){lf+=-dy/2;rt-=-dy/2;}else{int flare=Math.min(16,dy);lf-=(lf-port-3)*flare/19;rt+=(star-rt-3)*flare/19;}
            if(y>=SEA-10&&y<DECK-1&&x>=lf&&x<=rt){
                if(y<SEA)return Blocks.RED_TERRACOTTA;if(y<SEA+2)return Blocks.BLACK_CONCRETE;
                boolean edge=x==lf||x==rt;
                if(edge&&dy>=11&&dy<=15&&z>68&&z<309&&z%49>5&&z%49<28)return Blocks.GRAY_CONCRETE;
                if(edge&&dy==16&&z%49>5&&z%49<28)return Blocks.SMOOTH_STONE;
                if(edge&&dy==8&&z%9==0)return Blocks.POLISHED_ANDESITE;
                return dy<6?Blocks.ANDESITE:Blocks.LIGHT_GRAY_CONCRETE;}
            int edgeDist=Math.min(x-port,star-x);
            int shelf=Math.floorMod(z-54,67);if(z>50&&z<315&&shelf<23&&edgeDist<=7){int cut=Math.min(4,Math.min(shelf,22-shelf));
                if(edgeDist>=4-cut&&dy==12)return Blocks.SMOOTH_STONE;
                if(edgeDist==4-cut&&dy==13&&shelf%3!=0)return Blocks.IRON_BARS;
                if(dy>=6&&dy<12&&edgeDist>=Math.max(4-cut,13-dy)&&shelf>=4&&shelf<=19)return Blocks.ANDESITE;}
            if(z>34&&z<322&&edgeDist<=3&&y==DECK-3)return Blocks.SMOOTH_STONE;
            if(dy==11&&edgeDist<=5&&z>=85&&z<290&&z%64>=24&&z%64<32)return edgeDist==1?Blocks.ORANGE_TERRACOTTA:Blocks.LIGHT_GRAY_CONCRETE;
            if(z>34&&z<322&&edgeDist<2&&y==DECK-2&&z%4==0)return Blocks.IRON_BARS;
            if(z>58&&z<305&&edgeDist>=2&&edgeDist<=5&&y>=DECK-7&&y<=DECK-5&&z%29>=4&&z%29<12)return y==DECK-6?Blocks.QUARTZ_BLOCK:Blocks.POLISHED_ANDESITE;
            if(y==DECK||y==DECK-1){if(y==DECK-1&&x==49&&(z==150||z==216))return Blocks.BLUE_CONCRETE;
                if(y==DECK&&x==49&&(z==150||z==216))return Blocks.LODESTONE;
                if(y==DECK&&x==50&&(z==150||z==216))return Blocks.AIR;
                if(y<DECK)return edgeDist<=2?Blocks.ANDESITE:Blocks.LIGHT_GRAY_CONCRETE;return paint(x,z,port,star);}
            if(y>DECK){var b=island(x,z,y-DECK);if(b!=null)return b;}
        }
        if(worldX>=568&&worldX<608)return null;
        if(worldX<568&&worldZ>=1300&&worldZ<=1784&&worldX>=332){if(y>47&&y<=SEA)return Blocks.WATER;if(y==47)return Blocks.GRAVEL;}
        return null;
    }
    private HarborLayout(){}
}
