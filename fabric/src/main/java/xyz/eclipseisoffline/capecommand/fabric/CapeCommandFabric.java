package xyz.eclipseisoffline.capecommand.fabric;

import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.modprotocol.v1.ModProtocolRegistry;
import net.fabricmc.fabric.api.modprotocol.v1.RemoteModVersionLookup;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import xyz.eclipseisoffline.capecommand.CapeCommand;

import java.nio.file.Path;
import java.util.function.Consumer;

public class CapeCommandFabric extends CapeCommand implements ModInitializer {
    private static final Identifier PROTOCOL = CapeCommand.id("mod");

    @Override
    public void onInitialize() {
        initialize();

        ModMetadata mod = FabricLoader.getInstance().getModContainer(MOD_ID).orElseThrow().getMetadata();
        ModProtocolRegistry.register(PROTOCOL, mod.getName(), mod.getVersion().getFriendlyString(), "*");
    }

    @Override
    protected void registerCommands(Consumer<CommandDispatcher<CommandSourceStack>> registerer) {
        CommandRegistrationCallback.EVENT.register((dispatcher, _, _) -> registerer.accept(dispatcher));
    }

    @Override
    protected boolean hasCapeCommand(ServerPlayer player) {
        return RemoteModVersionLookup.getRemoteMods(player).contains(PROTOCOL);
    }

    @Override
    protected Path getConfigDir() {
        return FabricLoader.getInstance().getConfigDir();
    }
}
