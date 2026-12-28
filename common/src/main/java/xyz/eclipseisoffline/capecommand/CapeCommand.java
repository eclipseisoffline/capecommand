package xyz.eclipseisoffline.capecommand;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundChangeDifficultyPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.eclipseisoffline.capecommand.mixin.ChunkMapAccessor;
import xyz.eclipseisoffline.capecommand.mixin.ServerConfigurationPacketListenerImplAccessor;
import xyz.eclipseisoffline.capecommand.mixin.ServerPlayerAccessor;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

public abstract class CapeCommand {
    public static final String MOD_ID = "capecommand";
    public static final CustomPacketPayload.Type<CustomPacketPayload> INSTALLED_PAYLOAD = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(MOD_ID, "installed"));
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    private static @Nullable CapeConfig config;

    protected CapeCommand() {}

    protected void initialize() {
        LOGGER.info("Initialising cape command");
        LOGGER.info("Trying to load config, if it exists");
        config = CapeConfig.readFromConfig(getConfigDir());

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
                                    if (cape.requiresClient() && !config.hasCapeCommand(player)) {
                                        throw new SimpleCommandExceptionType(Component.literal("This cape requires you to install the Cape Command mod locally")).create();
                                    }

                                    config.setPlayerCape(context.getSource().getPlayerOrException().getGameProfile(), cape);

                                    reloadPlayerSkin(context.getSource());
                                    context.getSource().sendSuccess(() -> Component.literal("Now wearing cape \"" + capeString.toLowerCase() + "\""), true);

                                    if (config.isGeyserAvailable()) {
                                        context.getSource().sendSuccess(() -> Component.literal("Note that this cape is only visible to you, bedrock players, and other Java players that have Cape Command installed"), false);
                                    } else {
                                        context.getSource().sendSuccess(() -> Component.literal("Note that this cape is only visible to you and other players that have Cape Command installed"), false);
                                    }

                                    return 0;
                                })
                        )
                        .then(Commands.literal("reset")
                                .executes(context -> {
                                    config.resetPlayerCape(context.getSource().getPlayerOrException().getGameProfile());
                                    reloadPlayerSkin(context.getSource());
                                    context.getSource().sendSuccess(() -> Component.literal("Cape reset"), true);
                                    return 0;
                                })
                        )
                )
        );

        LOGGER.info("Registering server network handlers");
        registerClientboundConfigurationCustomPayloadType(INSTALLED_PAYLOAD, new StreamCodec<>() {
            @Override
            public CustomPacketPayload decode(FriendlyByteBuf input) {
                throw new AssertionError("This payload should not be sent");
            }

            @Override
            public void encode(FriendlyByteBuf output, CustomPacketPayload value) {
                throw new AssertionError("This payload should not be sent");
            }
        });
        registerConfigurationNetworkingHandler(configurationPacketListener -> {
            GameProfile profile = ((ServerConfigurationPacketListenerImplAccessor) configurationPacketListener).getGameProfile();
            config.unregisterCapeCommandPlayer(profile);
            if (canSendCustomPayload(configurationPacketListener, INSTALLED_PAYLOAD)) {
                LOGGER.info("Player {} has cape commands installed client side", profile.name());
                config.registerCapeCommandPlayer(profile);
            }
        });
    }

    protected void initializeClient() {
        LOGGER.info("Registering client network handlers");
        registerClientboundCustomPayloadHandler(INSTALLED_PAYLOAD, _ -> {});
    }

    protected abstract void registerCommands(Consumer<CommandDispatcher<CommandSourceStack>> registerer);

    protected abstract void registerConfigurationNetworkingHandler(Consumer<ServerConfigurationPacketListenerImpl> handler);

    protected abstract <T extends CustomPacketPayload> void registerClientboundConfigurationCustomPayloadType(CustomPacketPayload.Type<T> type, StreamCodec<? super FriendlyByteBuf, T> codec);

    protected abstract boolean canSendCustomPayload(ServerConfigurationPacketListenerImpl configurationPacketListener, CustomPacketPayload.Type<?> type);

    protected abstract <T extends CustomPacketPayload> void registerClientboundCustomPayloadHandler(CustomPacketPayload.Type<T> type, Consumer<T> handler);

    protected abstract Path getConfigDir();

    public static CapeConfig getConfig() {
        if (config == null) {
            throw new IllegalStateException("CapeConfig accessed before it was loaded");
        }
        return config;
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
