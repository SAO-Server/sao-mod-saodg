package cn.saodg.platform.forge;

import cn.saodg.application.CompatibilityService;
import cn.saodg.bootstrap.Saodg;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.fml.ModList;

public final class SaodgCommands {
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("saodg")
                .executes(context -> {
                    context.getSource().sendSuccess(() -> Component.translatable("saodg.command.intro"), false);
                    return 1;
                })
                .then(Commands.literal("admin").requires(source -> source.hasPermission(2))
                        .then(Commands.literal("status").executes(context -> status(context.getSource())))));
    }

    private static int status(CommandSourceStack source) {
        String version = ModList.get().getModContainerById(Saodg.MOD_ID)
                .orElseThrow().getModInfo().getVersion().toString();
        source.sendSuccess(() -> Component.translatable("saodg.command.status", version,
                SaodgNetwork.PROTOCOL_VERSION, SaodgConfig.PRESET.get().name(),
                SaodgConfig.MAX_PLAYERS.get(), SaodgConfig.MAX_CONCURRENT_RUNS.get()), false);
        for (String blocker : CompatibilityService.admissionBlockers()) {
            source.sendSuccess(() -> Component.translatable(blocker), false);
        }
        return 1;
    }

    private SaodgCommands() {}
}
