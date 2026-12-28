package xyz.eclipseisoffline.capecommand.neoforge;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import xyz.eclipseisoffline.capecommand.CapeCommand;
import xyz.eclipseisoffline.capecommand.mixin.ServerConfigurationPacketListenerImplAccessor;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

@Mod(CapeCommand.MOD_ID)
public class CapeCommandNeoForge extends CapeCommand {
    private final IEventBus modBus;
    private final List<GameProfile> playersWithCapeCommand = new ObjectArrayList<>();

    public CapeCommandNeoForge(IEventBus bus, Dist dist) {
        modBus = bus;
        initialize();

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
            playersWithCapeCommand.remove(profile);
            if (canSendCustomPayload(configurationPacketListener, INSTALLED_PAYLOAD)) {
                LOGGER.info("Player {} has cape commands installed client side", profile.name());
                playersWithCapeCommand.add(profile);
            }
        });

        if (dist.isClient()) {
            LOGGER.info("Registering client network handlers");
            registerClientboundCustomPayloadHandler(INSTALLED_PAYLOAD, _ -> {});
        }
    }

    @Override
    protected void registerCommands(Consumer<CommandDispatcher<CommandSourceStack>> registerer) {
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, event -> registerer.accept(event.getDispatcher()));
    }

    protected void registerConfigurationNetworkingHandler(Consumer<ServerConfigurationPacketListenerImpl> handler) {
        modBus.addListener(RegisterConfigurationTasksEvent.class, event -> handler.accept((ServerConfigurationPacketListenerImpl) event.getListener()));
    }

    protected <T extends CustomPacketPayload> void registerClientboundConfigurationCustomPayloadType(CustomPacketPayload.Type<T> type, StreamCodec<? super FriendlyByteBuf, T> codec) {
        modBus.addListener(RegisterPayloadHandlersEvent.class, event -> event.registrar("0")
                .optional()
                .configurationToClient(type, codec));
    }

    protected boolean canSendCustomPayload(ServerConfigurationPacketListenerImpl configurationPacketListener, CustomPacketPayload.Type<?> type) {
        return configurationPacketListener.hasChannel(type);
    }

    protected <T extends CustomPacketPayload> void registerClientboundCustomPayloadHandler(CustomPacketPayload.Type<T> type, Consumer<T> handler) {
        modBus.addListener(RegisterClientPayloadHandlersEvent.class, event -> event.register(type, (payload, _) -> handler.accept(payload)));
    }

    @Override
    protected boolean hasCapeCommand(ServerPlayer player) {
        return playersWithCapeCommand.contains(player.getGameProfile());
    }

    @Override
    protected Path getConfigDir() {
        return FMLLoader.getCurrent().getGameDir().resolve("config");
    }
}
