package com.codex.blacklight.infection;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.codex.blacklight.infection.TissueMorphogenesis.*;

class TissueChimeraTest {
    @Test void quadrupedsRemodelTheirOwnFrameInsteadOfStackingHumanTorsosAndExtraHeads(){
        var a=TissueChimera.assemble(spiderBody(),1,List.of(new TissueChimera.Donor("minecraft:zombie",source(0),human())));
        assertFalse(a.uprightUpper());assertTrue(a.pieces().isEmpty());
        var b=TissueChimera.assemble(spiderBody(),2,List.of(new TissueChimera.Donor("mod:human_a",source(0),human()),new TissueChimera.Donor("mod:human_b",source(0),human())));
        assertEquals(1,b.pieces().stream().filter(p->p.name().equals("upper_body_fusion")).count());
        assertFalse(b.pieces().stream().anyMatch(p->p.name().equals("donor_neck_fusion")));
    }
    @Test void numberedAppendagesRemainSeparateLimbsInsteadOfBecomingTheTrunk(){
        assertEquals(2,TissueChimera.appendageRole("root/tentacle0",0));assertEquals(3,TissueChimera.appendageRole("root/tentacle_7",0));
        assertEquals(0,TissueChimera.appendageRole("root/body",0));assertEquals(6,TissueChimera.appendageRole("root/tail",6));
    }
    @Test void softGraftsExcludeTheTrunkAndKeepAllSurfacesOfEachLimb(){
        var parts=new ArrayList<TissueChimera.Part>();parts.add(part("very_long_body",0,-2,-30,-2,4,90,4));
        for(int i=0;i<10;i++)parts.add(part("tentacle_surface_"+i,2,4,8,-2,2,12,2));
        var body=new TissueChimera.Body(parts,TissueChimera.bounds(parts.stream().flatMap(p->p.vertices().stream()).toList()));
        var a=TissueChimera.assemble(spiderBody(),0,List.of(new TissueChimera.Donor("minecraft:squid",source(1),body)));
        assertFalse(a.pieces().stream().anyMatch(p->p.name().equals("very_long_body")));
        assertEquals(10,a.pieces().stream().filter(p->p.name().startsWith("tentacle_surface_")).count());
        for(var p:a.pieces())if(p.name().startsWith("tentacle_surface_")){
            assertTrue(p.root().y()>spiderBody().low().y()&&p.root().y()<spiderBody().high().y());
            assertTrue(TissueChimera.bounds(p.vertices()).high().y()<=23.001F,"appendages must stay above the native support floor");
        }
    }
    @Test void aForeignUpperBodyDoesNotDoubleExpandItsNativeSupportingBody(){
        var baseline=new TissueEvolution.State(4,.5F,.3F,.1F,0,0);
        var inherited=new TissueEvolution.State(4,2,2,2,2,2,new TissueAggregate.Form(1.2F,.2F,0,.8F,.3F));
        assertEquals(inherited,TissueChimera.receiverEvolution(baseline,inherited,0));
        var middle=TissueChimera.receiverEvolution(baseline,inherited,.5F);
        var fused=TissueChimera.receiverEvolution(baseline,inherited,1);
        assertTrue(middle.muscle()>fused.muscle());assertTrue(fused.muscle()>baseline.muscle());
        assertEquals(.6F,middle.aggregate().amount(),.0001F);assertFalse(fused.aggregate().active());
        assertEquals(2,inherited.jaw());assertEquals(1.2F,inherited.aggregate().amount());
    }
    private static TissueChimera.Part part(String name,int role,float x,float y,float z,float w,float h,float d){
        var vertices=new ArrayList<V>();for(float a:new float[]{x,x+w})for(float b:new float[]{y,y+h})for(float c:new float[]{z,z+d})vertices.add(new V(a,b,c));
        return new TissueChimera.Part(name,role,new V(x,y,z),List.copyOf(vertices),List.of(new int[]{0,1,3,2}));
    }
    private static TissueChimera.Body human(){var p=List.of(part("body",0,-4,0,-2,8,12,4),part("head",1,-4,-8,-4,8,8,8),part("right_arm",2,-8,0,-2,4,12,4),part("left_arm",3,4,0,-2,4,12,4),part("right_leg",4,-4,12,-2,4,12,4),part("left_leg",5,0,12,-2,4,12,4));return new TissueChimera.Body(p,TissueChimera.bounds(p.stream().flatMap(a->a.vertices().stream()).toList()));}
    private static Box spiderBody(){return new Box(new V(-6,11,-5),new V(6,19,9));}
    private static TissueInheritance.BodySource source(int plan){return new TissueInheritance.BodySource(plan,42,0,1);}
    private static TissueInheritance eat(TissueInheritance self,String species,int plan){return self.inherit(UUID.randomUUID(),TissueInheritance.EMPTY,1,216000,42,504000,TissueInheritance.Rules.DEFAULT,plan,TissueCore.MUSCLE,TissueCore.TENDON,species);}
    @Test void aSpiderEatingHumanoidGainsACompleteUpperBodyRatherThanAnotherWeapon(){
        var cephalothorax=new Box(new V(-4,11,-5),new V(4,19,3));
        var a=TissueChimera.assemble(spiderBody(),2,List.of(new TissueChimera.Donor("minecraft:zombie",source(0),human())),cephalothorax);
        assertTrue(a.uprightUpper());assertEquals(Set.of("minecraft:zombie"),a.species());
        for(int role:new int[]{0,1,2,3})assertTrue(a.pieces().stream().anyMatch(p->p.role()==role));
        assertFalse(a.pieces().stream().anyMatch(p->p.role()==4||p.role()==5),"native spider legs remain the lower body; no dangling human legs");
        assertTrue(a.pieces().stream().anyMatch(p->p.name().equals("upper_body_fusion")));
        assertTrue(a.pieces().stream().filter(p->p.name().equals("body")).allMatch(p->p.root().z()>-5&&p.root().z()<3),"the waist joins body tissue, never the separate head in front of it");
        assertTrue(a.pieces().stream().filter(p->p.role()==0).filter(p->!p.name().contains("fusion")).allMatch(p->TissueChimera.bounds(p.vertices()).high().y()<cephalothorax.low().y()+2),"the whole torso remains above the fusion surface, rather than being buried in the old head");
        assertTrue(TissueChimera.bounds(a.pieces().stream().flatMap(p->p.vertices().stream()).toList()).low().y()<spiderBody().low().y()-8);
    }
    @Test void theUpperBodySocketStaysInsideTheThoraxInEveryAxis(){
        var thorax=new Box(new V(-3,10,-4),new V(3,18,6));
        var a=TissueChimera.assemble(spiderBody(),2,List.of(new TissueChimera.Donor("minecraft:zombie",source(0),human())),thorax);
        V root=a.upper().root();
        assertTrue(root.x()>thorax.low().x()&&root.x()<thorax.high().x());
        assertTrue(root.y()>thorax.low().y()&&root.y()<thorax.high().y());
        assertTrue(root.z()>thorax.low().z()&&root.z()<thorax.high().z());
    }
    @Test void bodiesGrowAsConnectedAssembliesAndArmsAnimateIndependently(){
        var a=TissueChimera.assemble(spiderBody(),2,List.of(new TissueChimera.Donor("minecraft:zombie",source(0),human())));
        for(var p:a.pieces())for(var v:TissueChimera.pose(p,0,0,0,0,0,0))assertEquals(p.root(),v);
        var arm=a.pieces().stream().filter(p->p.role()==2).findFirst().orElseThrow();var torso=a.pieces().stream().filter(p->p.name().equals("body")).findFirst().orElseThrow();
        assertNotEquals(TissueChimera.pose(arm,1,0,0,0,0,0),TissueChimera.pose(arm,1,0,0,1,0,0));
        assertEquals(TissueChimera.pose(torso,1,0,0,0,0,0),TissueChimera.pose(torso,1,0,0,1,0,0));
    }
    @Test void sameWeaponCategoryDoesNotEraseDifferentDonorSpecies(){
        var a=eat(eat(TissueInheritance.EMPTY,"minecraft:zombie",0),"minecraft:cow",1);
        assertEquals(1,a.organs().size());assertEquals(2,a.sources().size());assertEquals(2,a.acquiredOrgans());
        assertEquals(504000,a.sources().get("minecraft:zombie").age());assertTrue(a.sources().get("minecraft:zombie").authored().active());
        assertEquals(TissueCore.TENDON.key(),a.sources().get("minecraft:zombie").nativeCore());
        var matured=a.digest(3600,true,1,216000,TissueInheritance.Rules.DEFAULT,TissueCore.MUSCLE);
        assertEquals(1,TissueChimera.growth(matured.sources().get("minecraft:zombie"),0));
        assertEquals(0,TissueChimera.growth(a.sources().get("minecraft:zombie"),0));assertFalse(matured.qualified());
    }
    @Test void ancestrySurvivesRepeatedMealsAndIsInheritedWithoutMintingExtraMeals(){
        var donor=eat(TissueInheritance.EMPTY,"minecraft:cow",1).digest(3600,true,1,216000,TissueInheritance.Rules.DEFAULT,TissueCore.MUSCLE);
        var a=TissueInheritance.EMPTY.inherit(UUID.randomUUID(),donor,1,216000,42,504000,TissueInheritance.Rules.DEFAULT,2,TissueCore.MUSCLE,TissueCore.TENDON,"minecraft:spider");
        assertEquals(Set.of("minecraft:cow","minecraft:spider"),a.sources().keySet());assertEquals(1,a.meals());
        a=eat(a,"minecraft:spider",2);assertEquals(2,a.sources().get("minecraft:spider").portions());
        assertEquals(2,a.sources().size());
        assertEquals(donor.sources().get("minecraft:cow").authored(),a.sources().get("minecraft:cow").authored());
    }
    @Test void rejectedOrZeroGainOperationsCannotInventDonorAnatomy(){
        var a=TissueInheritance.EMPTY.inherit(UUID.randomUUID(),TissueInheritance.EMPTY,1,216000,42,504000,new TissueInheritance.Rules(0,300,6,1000),0,TissueCore.MUSCLE,TissueCore.TENDON,"minecraft:zombie");
        assertTrue(a.sources().isEmpty());
        assertSame(TissueInheritance.EMPTY,TissueInheritance.EMPTY.inherit(null,TissueInheritance.EMPTY,1,216000,42,504000,TissueInheritance.Rules.DEFAULT,0,TissueCore.MUSCLE,TissueCore.TENDON,"minecraft:zombie"));
    }
    @Test void twoHumanoidDonorsDoNotStackTwoTorsosInOneSocket(){
        var a=TissueChimera.assemble(spiderBody(),2,List.of(new TissueChimera.Donor("mod:human_a",source(0),human()),new TissueChimera.Donor("mod:human_b",source(0),human())));
        assertEquals(1,a.pieces().stream().filter(p->p.name().equals("upper_body_fusion")).count());
        assertFalse(TissueChimera.assemble(spiderBody(),0,List.of(new TissueChimera.Donor("minecraft:zombie",source(0),human()))).uprightUpper());
    }
    @Test void completeDonorOrganProfilesAndAppearanceSurviveDigestionAndAncestry(){
        var gene=new TissueInheritance.Organ(280,0,0,0,TissueInheritance.BLADE,927,2);
        var prey=new TissueInheritance(Map.of(TissueCore.BLADE,gene),7,800,false,null,1,7);
        var a=TissueInheritance.EMPTY.inherit(UUID.randomUUID(),prey,1,216000,42,504000,TissueInheritance.Rules.DEFAULT,0,TissueCore.MUSCLE,TissueCore.TENDON,"minecraft:zombie","{Type:\"minecraft:zombie\",Humanoid:1b}");
        assertEquals(gene,a.sources().get("minecraft:zombie").genes().get(TissueCore.BLADE));
        a=a.digest(3600,true,1,216000,TissueInheritance.Rules.DEFAULT,TissueCore.MUSCLE);
        assertEquals(gene,a.sources().get("minecraft:zombie").genes().get(TissueCore.BLADE));assertTrue(a.sources().get("minecraft:zombie").appearance().contains("Humanoid"));
        var descendant=TissueInheritance.EMPTY.inherit(UUID.randomUUID(),a,1,216000,42,504000,TissueInheritance.Rules.DEFAULT,2,TissueCore.MUSCLE,TissueCore.TENDON,"minecraft:spider");
        assertEquals(a.sources().get("minecraft:zombie").genes(),descendant.sources().get("minecraft:zombie").genes());assertEquals(1,descendant.meals());
    }
    @Test void wingedDonorGraftsAnimatedWingsAndTailOntoQuadruped(){
        var parts=List.of(
                part("Body",0,-4,0,-6,8,8,14),part("Head",1,-3,-6,-10,6,6,6),
                part("WingR",2,-14,-1,-2,10,3,8),part("WingL",3,4,-1,-2,10,3,8),
                part("Tail1",6,-2,2,8,4,3,10));
        var donorBody=new TissueChimera.Body(parts,TissueChimera.bounds(parts.stream().flatMap(p->p.vertices().stream()).toList()));
        var a=TissueChimera.assemble(spiderBody(),1,List.of(new TissueChimera.Donor("iceandfire:hippogryph",source(1),donorBody)));
        assertTrue(a.pieces().stream().anyMatch(p->p.name().equals("wing_fusion")));
        assertTrue(a.pieces().stream().anyMatch(p->p.name().equals("tail_fusion")));
        var wing=a.pieces().stream().filter(p->p.role()==7||p.role()==8).findFirst().orElseThrow();
        assertNotEquals(TissueChimera.pose(wing,1,0,0,0,0,0),TissueChimera.pose(wing,1,0,0,0,12,0));
    }
    @Test void radialDonorGraftsSpiderLegsOntoHumanoidAndQuadrupedWithoutFloorClipping(){
        var spiderParts=new ArrayList<TissueChimera.Part>();
        spiderParts.add(part("body",0,-4,12,-4,8,6,10));
        spiderParts.add(part("head",1,-3,12,-10,6,6,6));
        for(int i=0;i<4;i++){
            spiderParts.add(part("right_leg_"+i,4,-16,13,-3+i*3,12,2,2));
            spiderParts.add(part("left_leg_"+i,5,4,13,-3+i*3,12,2,2));
        }
        var donorBody=new TissueChimera.Body(spiderParts,TissueChimera.bounds(spiderParts.stream().flatMap(p->p.vertices().stream()).toList()));
        for(int plan:new int[]{0,1}){
            var a=TissueChimera.assemble(spiderBody(),plan,List.of(new TissueChimera.Donor("minecraft:spider",source(2),donorBody)),null,24F,6);
            assertTrue(a.pieces().stream().anyMatch(p->p.name().equals("radial_limb_fusion")));
            var legs=a.pieces().stream().filter(p->p.role()==9||p.role()==10).toList();
            assertTrue(legs.size()>=4);
            for(var l:legs)assertTrue(TissueChimera.bounds(l.vertices()).high().y()<=24.001F);
        }
    }
    @Test void beastDonorGraftsHeavyForelimbsOntoUprightHumanoidOnly(){
        var gorillaParts=List.of(
                part("body",0,-5,4,-4,10,12,8),part("head",1,-4,-4,-4,8,8,8),
                part("armRight",2,-11,4,-3,6,14,6),part("armLeft",3,5,4,-3,6,14,6));
        var donorBody=new TissueChimera.Body(gorillaParts,TissueChimera.bounds(gorillaParts.stream().flatMap(p->p.vertices().stream()).toList()));
        var upright=TissueChimera.assemble(new Box(new V(-4,0,-2),new V(4,12,2)),0,List.of(new TissueChimera.Donor("alexsmobs:gorilla",source(1),donorBody)),null,24F,4);
        assertTrue(upright.pieces().stream().anyMatch(p->p.name().equals("heavy_arm_fusion")));
        assertTrue(upright.pieces().stream().anyMatch(p->p.role()==2||p.role()==3));
        var quad=TissueChimera.assemble(spiderBody(),1,List.of(new TissueChimera.Donor("alexsmobs:gorilla",source(1),donorBody)));
        assertTrue(quad.pieces().isEmpty());
    }
    @Test void ultraLateGameInfiniteChimeraUnlocksBeyondSixBaseSlots(){
        assertEquals(0,TissueChimera.apexTier(TissueInheritance.EMPTY));
        var midOrgans=Map.of(TissueCore.HORN,new TissueInheritance.Organ(500,0,0,0,1,1),TissueCore.CARAPACE,new TissueInheritance.Organ(500,0,0,0,0,1));
        assertEquals(1,TissueChimera.apexTier(new TissueInheritance(midOrgans,12,2000,true,null,1,7,Map.of(),Map.of("minecraft:spider",source(2)))));
        var ultraOrgans=new EnumMap<TissueCore,TissueInheritance.Organ>(TissueCore.class);
        for(var c:List.of(TissueCore.BLADE,TissueCore.CARAPACE,TissueCore.HORN,TissueCore.HEART,TissueCore.CHELA,TissueCore.HYDROSTAT))
            ultraOrgans.put(c,new TissueInheritance.Organ(1200,0,0,0,TissueInheritance.BLADE|TissueInheritance.CLAWS,1,1));
        var ultraGenes=new TissueInheritance(ultraOrgans,24,5000,true,null,2,10,Map.of(),Map.of("minecraft:spider",source(2),"iceandfire:hippogryph",source(1),"alexsmobs:gorilla",source(1),"minecraft:squid",source(1)));
        assertEquals(2,TissueChimera.apexTier(ultraGenes));
        assertEquals(TissueChimera.APEX_ALL_ORGANS,TissueChimera.apexMask(ultraGenes));

        var donorParts=List.of(part("body",0,-4,0,-6,8,8,14),part("WingR",2,-14,-1,-2,10,3,8),part("WingL",3,4,-1,-2,10,3,8),part("Tail1",6,-2,2,8,4,3,10));
        var donorBody=new TissueChimera.Body(donorParts,TissueChimera.bounds(donorParts.stream().flatMap(p->p.vertices().stream()).toList()));
        var apex=TissueChimera.assemble(new Box(new V(-4,0,-2),new V(4,12,2)),0,List.of(new TissueChimera.Donor("iceandfire:hippogryph",source(1),donorBody)),null,24F,6,false,2,TissueChimera.APEX_ALL_ORGANS);
        for(String prefix:List.of("sovereign_halo","dorsal_fin_","reactor_core","seraph_feather_","floating_spine_","twin_tail_")){
            assertTrue(apex.pieces().stream().anyMatch(p->p.name().startsWith(prefix)),"Expected ultra-late organ "+prefix);
        }
        for(var p:apex.pieces())assertTrue(TissueChimera.bounds(p.vertices()).high().y()<=24.001F,"Organ clipped floor: "+p.name());
    }
    @Test void ultraLateGameApexGrowthScalesSignificantlyBeyondEarlyStage(){
        var earlyGenes=new TissueInheritance(Map.of(TissueCore.JAW,new TissueInheritance.Organ(105,0,0,0,0,4)),1,105,false,null,1);
        assertTrue(earlyGenes.scaleFactor()>1F&&earlyGenes.scaleFactor()<1.2F);
        float base300=TissueEvolution.desiredScale(300L*TissueEvolution.GENERATION_TICKS);
        assertTrue(base300>=16.5F&&base300<=18.5F,"Expected 300-day baseline scale to hit 35-42 blocks on ~2-block mobs, got "+base300);
        assertEquals(33.8F,TissueEvolution.applyScaleMultiplier(17.4F,2.0D),.01F);
        assertEquals(1F,TissueEvolution.applyScaleMultiplier(1F,5.0D),.0001F);
        var ultraOrgans=new EnumMap<TissueCore,TissueInheritance.Organ>(TissueCore.class);
        for(var c:List.of(TissueCore.BLADE,TissueCore.CARAPACE,TissueCore.HORN,TissueCore.HEART,TissueCore.CHELA,TissueCore.HYDROSTAT,TissueCore.CREST,TissueCore.MUSCLE))
            ultraOrgans.put(c,new TissueInheritance.Organ(800,0,0,0,TissueInheritance.BLADE|TissueInheritance.CLAWS,1,1));
        var titanGenes=new TissueInheritance(ultraOrgans,26,4500,true,null,3,12,Map.of(),Map.of("iceandfire:hippogryph",source(1),"minecraft:spider",source(2),"minecraft:squid",source(1)));
        assertTrue(titanGenes.scaleFactor()>=2.2F,"Expected colossal late-game scaleFactor, got "+titanGenes.scaleFactor());
        assertTrue(TissueEvolution.desiredScale(240_000L)*titanGenes.scaleFactor()>=7.0F,"Expected colossal total scale");
    }
    @Test void distinctApexArchetypesDeBlockifyAndScaleAnimationSpeed(){
        var ultraOrgans=new EnumMap<TissueCore,TissueInheritance.Organ>(TissueCore.class);
        for(var c:List.of(TissueCore.BLADE,TissueCore.CARAPACE,TissueCore.HORN,TissueCore.HEART,TissueCore.CHELA,TissueCore.HYDROSTAT))
            ultraOrgans.put(c,new TissueInheritance.Organ(1200,0,0,0,TissueInheritance.BLADE|TissueInheritance.CLAWS,1,1));
        var ultraGenes=new TissueInheritance(ultraOrgans,24,5000,true,null,2,10,Map.of(),Map.of("minecraft:spider",source(2),"iceandfire:hippogryph",source(1),"alexsmobs:gorilla",source(1),"minecraft:squid",source(1)));

        assertEquals(TissueChimera.ARCHETYPE_SERAPH,TissueChimera.apexArchetype(0,ultraGenes));
        assertEquals(TissueChimera.ARCHETYPE_KAIJU,TissueChimera.apexArchetype(1,ultraGenes));
        assertEquals(TissueChimera.ARCHETYPE_ABYSSAL,TissueChimera.apexArchetype(2,ultraGenes));

        int seraphMask=TissueChimera.apexMask(0,ultraGenes);
        int kaijuMask=TissueChimera.apexMask(1,ultraGenes);
        int abyssalMask=TissueChimera.apexMask(2,ultraGenes);
        assertTrue((seraphMask&TissueChimera.APEX_CARAPACE_WRAP)!=0);
        assertTrue((seraphMask&TissueChimera.APEX_SERAPH_WINGS)!=0);
        assertTrue((kaijuMask&TissueChimera.APEX_KAIJU_SPIRES)!=0);
        assertEquals(0,kaijuMask&TissueChimera.APEX_SERAPH_WINGS,"Kaiju archetype must not sprout angel wings");
        assertTrue((abyssalMask&TissueChimera.APEX_ABYSSAL_CROWN)!=0);
        assertEquals(0,abyssalMask&TissueChimera.APEX_SERAPH_WINGS,"Abyssal archetype must not sprout angel wings");

        var donorParts=List.of(part("body",0,-4,0,-6,8,8,14),part("WingR",2,-14,-1,-2,10,3,8),part("WingL",3,4,-1,-2,10,3,8));
        var donorBody=new TissueChimera.Body(donorParts,TissueChimera.bounds(donorParts.stream().flatMap(p->p.vertices().stream()).toList()));
        var kaiju=TissueChimera.assemble(new Box(new V(-5,0,-6),new V(5,10,6)),1,List.of(new TissueChimera.Donor("iceandfire:hippogryph",source(1),donorBody)),null,24F,6,false,2,kaijuMask);
        assertTrue(kaiju.pieces().stream().anyMatch(p->p.name().startsWith("kaiju_spire_center_")));
        assertTrue(kaiju.pieces().stream().anyMatch(p->p.name().startsWith("behemoth_horn_")));
        assertTrue(kaiju.pieces().stream().anyMatch(p->p.name().equals("armored_tail_spine")));
        assertTrue(kaiju.pieces().stream().anyMatch(p->p.name().equals("apex_carapace_torso")));
        assertTrue(kaiju.pieces().stream().noneMatch(p->p.name().startsWith("seraph_")||p.name().startsWith("wing_")||p.name().startsWith("sovereign_halo")||p.name().startsWith("arachnid_")||p.name().startsWith("twin_tail_")),
                "Kaiju must strictly suppress wings, angel halo, spider legs, and twin whip tails");
        for(var p:kaiju.pieces())assertTrue(TissueChimera.bounds(p.vertices()).high().y()<=24.001F,"Kaiju organ clipped floor: "+p.name());

        var seraph=TissueChimera.assemble(new Box(new V(-4,0,-2),new V(4,12,2)),0,List.of(new TissueChimera.Donor("minecraft:spider",source(2),donorBody)),null,24F,6,false,2,seraphMask);
        assertTrue(seraph.pieces().stream().anyMatch(p->p.name().startsWith("seraph_feather_")));
        assertTrue(seraph.pieces().stream().noneMatch(p->p.name().startsWith("arachnid_")||p.name().startsWith("twin_tail_")),
                "Seraph must strictly suppress spider legs and twin whip tails");

        var abyssal=TissueChimera.assemble(new Box(new V(-6,4,-6),new V(6,10,6)),2,List.of(new TissueChimera.Donor("iceandfire:hippogryph",source(1),donorBody)),null,24F,6,false,2,abyssalMask);
        assertTrue(abyssal.pieces().stream().anyMatch(p->p.name().startsWith("abyssal_tendril_")));
        assertTrue(abyssal.pieces().stream().noneMatch(p->p.name().startsWith("seraph_")||p.name().startsWith("sovereign_halo")||p.name().equals("apex_carapace_torso")),
                "Abyssal must strictly suppress angel halo, wings, and humanoid cuirass");
        for(var p:abyssal.pieces())assertTrue(TissueChimera.bounds(p.vertices()).high().y()<=24.001F,"Abyssal organ clipped floor: "+p.name());

        var sculkKaiju=TissueChimera.apexPalette(TissueChimera.ARCHETYPE_KAIJU,"sculkhorde:sculk_ravager",1L);
        var magmaKaiju=TissueChimera.apexPalette(TissueChimera.ARCHETYPE_KAIJU,"alexsmobs:grizzly_bear",1L);
        var voidAbyssal=TissueChimera.apexPalette(TissueChimera.ARCHETYPE_ABYSSAL,"minecraft:spider",1L);
        var goldSeraph=TissueChimera.apexPalette(TissueChimera.ARCHETYPE_SERAPH,"spore:knight",1L);
        var crimsonSeraph=TissueChimera.apexPalette(TissueChimera.ARCHETYPE_SERAPH,"minecraft:zombie",1L);
        assertEquals(4,Set.of(sculkKaiju.veinRgb(),magmaKaiju.veinRgb(),voidAbyssal.veinRgb(),goldSeraph.veinRgb()).size());
        assertNotEquals(goldSeraph.veinRgb(),crimsonSeraph.veinRgb());

        float s1=TissueChimera.colossalAnimTimeScale(1F),s17=TissueChimera.colossalAnimTimeScale(17.4F),s124=TissueChimera.colossalAnimTimeScale(124F);
        assertEquals(1F,s1,.0001F);
        assertTrue(s1>s17&&s17>s124&&s124>0.1F,"Expected smooth slow-motion time scale attenuation: "+s1+" > "+s17+" > "+s124);
        assertEquals(1F,TissueChimera.colossalAnimTimeScale(Float.NaN),.0001F);
    }
}
