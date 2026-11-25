package com.codex.blacklight.city;

import java.lang.reflect.Method;
import java.util.Optional;
import net.minecraft.core.BlockPos;

/** Optional client-side QA navigator. The player's JAR and the city tests have no Baritone dependency. */
final class SurvivalNavigator {
    private final Object process;
    private final Method path;
    private final Method active;
    private final Object manager;
    private final Object controlManager;
    private final Object inputs;
    private final Method command;
    private final Method isInputForcedDown;
    private final Object behavior;
    private final Method isPathing;
    private final Method getPath;
    private final Method getCurrent;
    private final Method estimate;
    private final Method forceCancel;
    private final Method getInProgress;
    private final Method getPositions;
    private final Method getExecutorPosition;
    private final Method mostRecentControl;
    private final Method clearKeys;
    private Object lastGoal;
    private BlockPos lastGoalPos;
    private BlockPos lastPosition;
    private int stationaryTicks;
    private int vanillaFallbackTicks;
    private boolean huntMode;

    SurvivalNavigator() throws ReflectiveOperationException {
        var api = Class.forName("baritone.api.BaritoneAPI");
        Object provider = api.getMethod("getProvider").invoke(null);
        Object baritone = Class.forName("baritone.api.IBaritoneProvider").getMethod("getPrimaryBaritone").invoke(provider);
        var controller = Class.forName("baritone.api.IBaritone");
        behavior = controller.getMethod("getPathingBehavior").invoke(baritone);
        process = controller.getMethod("getCustomGoalProcess").invoke(baritone);
        path = Class.forName("baritone.api.process.ICustomGoalProcess").getMethod("setGoalAndPath", Class.forName("baritone.api.pathing.goals.Goal"));
        active = Class.forName("baritone.api.process.IBaritoneProcess").getMethod("isActive");
        var pathing = Class.forName("baritone.api.behavior.IPathingBehavior");
        isPathing = pathing.getMethod("isPathing");
        getPath = pathing.getMethod("getPath");
        estimate = pathing.getMethod("estimatedTicksToGoal");
        getCurrent = pathing.getMethod("getCurrent");
        forceCancel = pathing.getMethod("forceCancel");
        getInProgress = pathing.getMethod("getInProgress");
        getPositions = Class.forName("baritone.api.pathing.calc.IPath").getMethod("positions");
        getExecutorPosition = Class.forName("baritone.api.pathing.path.IPathExecutor").getMethod("getPosition");
        manager = controller.getMethod("getCommandManager").invoke(baritone);
        controlManager=controller.getMethod("getPathingControlManager").invoke(baritone);
        mostRecentControl=Class.forName("baritone.api.pathing.calc.IPathingControlManager").getMethod("mostRecentInControl");
        inputs=controller.getMethod("getInputOverrideHandler").invoke(baritone);
        var inputHandler=Class.forName("baritone.api.utils.IInputOverrideHandler");
        isInputForcedDown=inputHandler
                .getMethod("isInputForcedDown",Class.forName("baritone.api.utils.input.Input"));
        clearKeys=inputHandler.getMethod("clearAllKeys");
        command = Class.forName("baritone.api.command.manager.ICommandManager").getMethod("execute", String.class);
        command.invoke(manager, "set avoidance true");
        command.invoke(manager, "set mobAvoidanceRadius 24");
        command.invoke(manager, "set mobAvoidanceCoefficient 12");
        command.invoke(manager, "set allowPlace false");
        command.invoke(manager, "set allowBreak false");
        command.invoke(manager, "set allowSprint true");
        command.invoke(manager, "set renderPath false");
    }

    void setHuntMode(boolean on) throws ReflectiveOperationException {
        if (huntMode == on) return;
        huntMode = on;
        command.invoke(manager, on ? "set avoidance false" : "set avoidance true");
        command.invoke(manager, "set allowParkour false");
    }

    boolean isForcingRightClick() throws ReflectiveOperationException {
        var inputType = Class.forName("baritone.api.utils.input.Input");
        @SuppressWarnings({"rawtypes", "unchecked"})
        Object clickRight = Enum.valueOf((Class) inputType, "CLICK_RIGHT");
        return (boolean) isInputForcedDown.invoke(inputs, clickRight);
    }

    boolean travel(BlockPos at, BlockPos current, net.minecraft.client.player.LocalPlayer player,
                   boolean chest, int tick) throws ReflectiveOperationException {
        if(SurvivalJourney.openDoor(net.minecraft.client.Minecraft.getInstance(),tick,isForcingRightClick())){
            cancel();
            return true;
        }
        if(vanillaFallbackTicks>0){
            vanillaInput(player,at);
            if(--vanillaFallbackTicks==0){clearKeys.invoke(inputs);lastGoal=null;lastGoalPos=null;}
            return true;
        }
        if (tick % 20 != 0) return true;
        // Bobbing through two Y levels at the bank is not travel. For the actual chest
        // approach vertical mining still counts; overland measure horizontal displacement.
        if(lastPosition==null||chest&&!lastPosition.equals(current)
                ||Math.abs(lastPosition.getX()-current.getX())+Math.abs(lastPosition.getZ()-current.getZ())>=3){lastPosition=current.immutable();stationaryTicks=0;}
        else stationaryTicks=Math.min(1200,stationaryTicks+20);
        int stallLimit=huntMode?300:1200;
        if(stationaryTicks>=stallLimit){
            forceCancel.invoke(behavior);
            lastGoal=null;
            lastGoalPos=null;
            stationaryTicks=0;
            vanillaFallbackTicks=huntMode?160:1200;
            vanillaInput(player,at);
            return true;
        }
        Object pending = getInProgress.invoke(behavior);
        boolean calculating = pending instanceof Optional<?> optional && optional.isPresent();
        boolean running = (boolean) active.invoke(process) && ((boolean) isPathing.invoke(behavior) || calculating);
        if (huntMode && running && lastGoalPos != null && lastGoalPos.distManhattan(at) <= 6) {
            return true;
        }
        Object goal;
        if (chest) {
            goal = Class.forName("baritone.api.pathing.goals.GoalBlock").getConstructor(BlockPos.class).newInstance(at);
        } else {
            goal = Class.forName("baritone.api.pathing.goals.GoalXZ").getConstructor(int.class, int.class).newInstance(at.getX(), at.getZ());
        }
        if (!goal.equals(lastGoal) || tick % 100 == 0 && !running) {
            path.invoke(process, goal);
            lastGoal = goal;
            lastGoalPos = at.immutable();
        }
        return true;
    }

    private void vanillaInput(net.minecraft.client.player.LocalPlayer player,BlockPos target)
            throws ReflectiveOperationException {
        double dx=target.getX()+.5-player.getX(),dz=target.getZ()+.5-player.getZ();
        float yaw=(float)Math.toDegrees(Math.atan2(-dx,dz));
        player.setYRot(yaw);player.setYHeadRot(yaw);player.yBodyRot=yaw;
        var inputType=Class.forName("baritone.api.utils.input.Input");
        setInputForceState(inputType,"MOVE_FORWARD",true);
        setInputForceState(inputType,"MOVE_BACK",false);
        setInputForceState(inputType,"MOVE_LEFT",false);
        setInputForceState(inputType,"MOVE_RIGHT",false);
        setInputForceState(inputType,"JUMP",player.isInWater()||player.isUnderWater());
        setInputForceState(inputType,"SPRINT",player.getFoodData().getFoodLevel()>6);
        setInputForceState(inputType,"CLICK_LEFT",false);
        setInputForceState(inputType,"CLICK_RIGHT",false);
        setInputForceState(inputType,"SNEAK",false);
    }
    private void setInputForceState(Class<?> inputType,String name,boolean down)throws ReflectiveOperationException{
        @SuppressWarnings({"rawtypes","unchecked"}) Object input=Enum.valueOf((Class)inputType,name);
        isInputForcedDown.getDeclaringClass().getMethod("setInputForceState",inputType,boolean.class).invoke(inputs,input,down);
    }

    String status(net.minecraft.client.player.LocalPlayer player) throws ReflectiveOperationException {
        var goal = lastGoal;
        var pathState = getPath.invoke(behavior);
        int nodes=-1, index=-1;
        if(pathState instanceof Optional<?> optional&&optional.isPresent()){
            Object current=optional.get();
            Object positions=getPositions.invoke(current);
            if(positions instanceof java.util.List<?> list)nodes=list.size();
            Object executor=getCurrent.invoke(behavior);
            if(executor!=null)index=(int)getExecutorPosition.invoke(executor);
        }
        String recent=String.valueOf(mostRecentControl.invoke(controlManager));
        Object pending=getInProgress.invoke(behavior);
        boolean calculating=pending instanceof Optional<?> optional&&optional.isPresent();
        var inputType=Class.forName("baritone.api.utils.input.Input");
        var inputValues=(Object[])inputType.getMethod("values").invoke(null);
        var forced=new java.util.ArrayList<String>();
        for(var input:inputValues)if((boolean)isInputForcedDown.invoke(inputs,input))forced.add(input.toString());
        return "goal="+goal+";active="+active.invoke(process)+";pathing="+isPathing.invoke(behavior)
                +";hasPath="+(pathState instanceof Optional<?> optional&&optional.isPresent())
                +";nodes="+nodes+";index="+index+";eta="+estimate.invoke(behavior)+";calculating="+calculating
                +";stationaryTicks="+stationaryTicks+";control="+recent+";forced="+forced
                +";input="+player.input.getClass().getName()+":"+player.input.forwardImpulse+","+player.input.leftImpulse
                +":"+player.input.up+","+player.input.down+","+player.input.left+","+player.input.right+","+player.input.jumping;
    }

    void cancel() throws ReflectiveOperationException {
        vanillaFallbackTicks=0;stationaryTicks=0;lastPosition=null;lastGoalPos=null;
        if (lastGoal != null) {
            command.invoke(manager, "cancel");
            lastGoal = null;
        }
        clearKeys.invoke(inputs);
    }
}
