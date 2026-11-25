package com.codex.blacklight.command;

import com.codex.blacklight.swarm.SwarmController;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.Component;

/** Player-readable status for the same squads shown by the tactical controls. */
final class SwarmCommands {
    private SwarmCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> commands() {
        var group = Commands.argument("group", IntegerArgumentType.integer(1, 4));
        for (String mode : List.of("guard", "defend", "advance", "delegate", "resume", "off")) {
            var option = Commands.literal(mode).executes(context -> configure(context, mode, false));
            if ("defend".equals(mode) || "advance".equals(mode) || "delegate".equals(mode)) {
                option.then(Commands.argument("position", BlockPosArgument.blockPos()).executes(context -> configure(context, mode, true)));
            }
            group.then(option);
        }
        var delegateGroup = Commands.argument("group", IntegerArgumentType.integer(1, 4))
                .executes(context -> configure(context, "delegate", false))
                .then(Commands.argument("position", BlockPosArgument.blockPos())
                        .executes(context -> configure(context, "delegate", true)));
        var undelegateGroup = Commands.argument("group", IntegerArgumentType.integer(1, 4))
                .executes(context -> configure(context, "off", false));
        return Commands.literal("swarm")
                .then(Commands.literal("stance").then(group))
                .then(Commands.literal("delegate").then(delegateGroup))
                .then(Commands.literal("undelegate").then(undelegateGroup))
                .then(Commands.literal("status").executes(context -> {
            var player = context.getSource().getPlayerOrException();
            var state = SwarmController.snapshot(player);
            int[] groups = new int[4];
            for (var member : state.members()) {
                if (member.group() >= 1 && member.group() <= groups.length) groups[member.group() - 1]++;
            }
            var text = Component.translatable("command.blacklight.swarm.status_points", state.members().size(),
                    state.usedPoints(), state.capacity(), groups[0], groups[1], groups[2], groups[3],
                    Component.translatable(state.tactical() ? "command.blacklight.swarm.ready"
                            : "command.blacklight.swarm.locked"));
            context.getSource().sendSuccess(() -> text, false);
            return state.members().size();
        }));
    }

    private static int configure(CommandContext<CommandSourceStack> context, String mode, boolean positioned) throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        var position = positioned ? BlockPosArgument.getBlockPos(context, "position") : player.blockPosition();
        return SwarmController.setStance(player, "stance_" + mode, IntegerArgumentType.getInteger(context, "group"), position, List.of());
    }
}
