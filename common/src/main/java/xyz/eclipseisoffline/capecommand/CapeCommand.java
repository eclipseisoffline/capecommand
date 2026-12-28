package xyz.eclipseisoffline.capecommand;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundChangeDifficultyPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import org.geysermc.api.Geyser;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.eclipseisoffline.capecommand.mixin.ChunkMapAccessor;
import xyz.eclipseisoffline.capecommand.mixin.ServerPlayerAccessor;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

public abstract class CapeCommand {
    public static final String MOD_ID = "capecommand";
    public static final CustomPacketPayload.Type<CustomPacketPayload> INSTALLED_PAYLOAD = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(MOD_ID, "installed"));
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static @Nullable CapeCommand instance = null;

    private @Nullable CapeConfig config = null;
    private boolean geyserAvailable = false;

    protected CapeCommand() {}

    protected void initialize() {
        if (instance != null) {
            throw new IllegalStateException("Cape command was initialised twice!");
        }
        instance = this;

        LOGGER.info("Initialising cape command");
        LOGGER.info("Trying to load config, if it exists");
        config = CapeConfig.readFromConfig(getConfigDir());

        try {
            Class.forName("org.geysermc.api.Geyser");
            geyserAvailable = true;
            CapeCommand.LOGGER.info("Geyser compatibility enabled!");
        } catch (NoClassDefFoundError | ClassNotFoundException _) {}

        LOGGER.info("Registering cape command");
        registerCommands(dispatcher -> dispatcher.register(
                Commands.literal("cape")
                        .then(Commands.argument("name", StringArgument.word())
                                .suggests(SuggestionProviders.serverOnly(new CapeCommandSuggestionProvider()))
                                .executes(context -> {
                                    String capeString = StringArgument.getString(context, "name");
                                    Cape cape;
                                    try {
                                        cape = Cape.valueOf(capeString.toUpperCase());
                                    } catch (IllegalArgumentException exception) {
                                        throw new SimpleCommandExceptionType(Component.literal("Unknown cape")).create();
                                    }

                                    ServerPlayer player = context.getSource().getPlayerOrException();
                                    if (cape.isRestricted() && !canSendRestrictedCapes(player)) {
                                        throw new SimpleCommandExceptionType(Component.literal("This cape requires you to install the Cape Command mod locally")).create();
                                    }

                                    getConfig().setPlayerCape(context.getSource().getPlayerOrException().getGameProfile(), cape);

                                    reloadPlayerSkin(context.getSource());
                                    context.getSource().sendSuccess(() -> Component.literal("Now wearing cape \"" + capeString.toLowerCase() + "\""), true);

                                    if (geyserAvailable) {
                                        context.getSource().sendSuccess(() -> Component.literal("Note that this cape is only visible to you, bedrock players, and other Java players that have Cape Command installed"), false);
                                    } else {
                                        context.getSource().sendSuccess(() -> Component.literal("Note that this cape is only visible to you and other players that have Cape Command installed"), false);
                                    }

                                    return 0;
                                })
                        )
                        .then(Commands.literal("reset")
                                .executes(context -> {
                                    getConfig().resetPlayerCape(context.getSource().getPlayerOrException().getGameProfile());
                                    reloadPlayerSkin(context.getSource());
                                    context.getSource().sendSuccess(() -> Component.literal("Cape reset"), true);
                                    return 0;
                                })
                        )
                )
        );
    }

    public final CapeConfig getConfig() {
        return Objects.requireNonNull(config, "config must not be null at this point");
    }

    public final boolean canSendRestrictedCapes(ServerPlayer player) {
        return hasCapeCommand(player) || (geyserAvailable && Geyser.api().isBedrockPlayer(player.getUUID()));
    }

    protected abstract void registerCommands(Consumer<CommandDispatcher<CommandSourceStack>> registerer);

    protected abstract boolean hasCapeCommand(ServerPlayer player);

    protected abstract Path getConfigDir();

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    public static CapeCommand getInstance() {
        if (instance == null) {
            throw new IllegalStateException("CapeCommand accessed before it was loaded");
        }
        return instance;
    }

    private void reloadPlayerSkin(CommandSourceStack source) throws CommandSyntaxException {
        ChunkMap chunkMap = source.getLevel().getChunkSource().chunkMap;
        ServerPlayer player = source.getPlayerOrException();
        ChunkMap.TrackedEntity trackedPlayer = ((ChunkMapAccessor) chunkMap).getEntityMap().get(player.getId());

        for (ServerPlayer other : source.getServer().getPlayerList().getPlayers()) {
            other.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(player.getUUID())));
            other.connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(player)));

            if (other != player) {
                trackedPlayer.removePlayer(other);
                trackedPlayer.updatePlayer(other);
            } else {
                // "Respawn" the player to reload the skin on their client

                // Respawn player, which will show a "Loading terrain" screen
                player.connection.send(new ClientboundRespawnPacket(player.createCommonSpawnInfo(source.getLevel()), ClientboundRespawnPacket.KEEP_ALL_DATA));
                player.connection.send(new ClientboundChangeDifficultyPacket(source.getLevel().getDifficulty(), source.getLevel().getLevelData().isDifficultyLocked()));

                source.getServer().getPlayerList().sendPlayerPermissionLevel(player);

                // This is necessary to close the "Loading terrain" screen and go back to the world
                player.connection.teleport(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
                player.connection.resetPosition();

                player.stopUsingItem();

                player.connection.send(new ClientboundPlayerAbilitiesPacket(player.getAbilities()));
                source.getServer().getPlayerList().sendLevelInfo(player, source.getLevel());

                // Client clears these when respawning
                source.getServer().getPlayerList().sendAllPlayerInfo(player);
                source.getServer().getPlayerList().sendActivePlayerEffects(player);
                ((ServerPlayerAccessor) player).setLastSentExp(-1);
                ((ServerPlayerAccessor) player).setLastSentHealth(-1.0F);
                ((ServerPlayerAccessor) player).setLastSentFood(-1);
            }
        }
    }
}
