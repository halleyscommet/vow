package us.dingl.VowSMPPlugin.Commands;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import us.dingl.VowSMPPlugin.Commands.Vow.CommandUtil;
import us.dingl.VowSMPPlugin.Commands.Vow.SubCommand;
import us.dingl.VowSMPPlugin.Permissions;
import us.dingl.VowSMPPlugin.VowSMPPlugin;

/// /shop - the Culling Games point shop
public class ShopCommand implements SubCommand {

    private final VowSMPPlugin plugin;

    public ShopCommand(VowSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("shop")
                .requires(CommandUtil.permission(Permissions.SHOP))
                .executes(ctx -> {
                    plugin.getCullingShop().open(CommandUtil.requirePlayer(ctx));
                    return Command.SINGLE_SUCCESS;
                });
    }
}
