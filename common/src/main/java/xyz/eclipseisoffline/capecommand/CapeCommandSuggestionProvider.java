package xyz.eclipseisoffline.capecommand;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;

public class CapeCommandSuggestionProvider implements ServerOnlyCustomSuggestion {

    @Override
    public CompletableFuture<Suggestions> generate(MinecraftServer server,
                                                   CommandContext<? extends SuggestionContext> context,
                                                   SuggestionsBuilder builder) throws CommandSyntaxException {
        Entity entity = context.getSource().entity();
        if (entity instanceof ServerPlayer player) {
            boolean hasClient = CapeCommand.getConfig().hasCapeCommand(player);
            return SuggestionContext.suggest(Arrays.stream(Cape.values())
                    .filter(cape -> !cape.requiresClient() || hasClient)
                    .map(cape -> cape.toString().toLowerCase()), builder);
        }
        return Suggestions.empty();
    }
}
