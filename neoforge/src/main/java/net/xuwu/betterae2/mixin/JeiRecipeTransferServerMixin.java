package net.xuwu.betterae2.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.xuwu.betterae2.NetworkHandler;
import net.xuwu.betterae2.common.NetworkStorageSlot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Makes native JEI server transfers transactional when a network slot is a source. */
@Pseudo
@Mixin(targets = "mezz.jei.common.transfer.BasicRecipeTransferHandlerServer", remap = false)
public abstract class JeiRecipeTransferServerMixin
{
    // New JEI delegates setItems to setItemsWithResult; only initialize state in the
    // method doing the transfer. Legacy JEI validates and transfers directly in setItems.
    @Inject(method = "setItems", at = @At(value = "INVOKE",
            target = "Lmezz/jei/common/transfer/RecipeTransferUtil;"
                    + "validateSlots(Lnet/minecraft/world/entity/player/Player;Ljava/util/Collection;"
                    + "Ljava/util/Collection;Ljava/util/Collection;)Z", remap = false), remap = false, require = 0)
    private static void bbd$beginLegacyTransfer(Player player, List<?> operations,
                                                 List<Slot> recipeSlots, List<Slot> inventorySlots,
                                                 boolean maxTransfer, boolean requireCompleteSets,
                                                 CallbackInfo callbackInfo)
    {
        bbd$beginNetworkTransfer(player, inventorySlots);
    }

    @Inject(method = "setItemsWithResult", at = @At("HEAD"), remap = false, require = 0)
    private static void bbd$beginModernTransfer(Player player, List<?> operations,
                                                List<Slot> recipeSlots, List<Slot> inventorySlots,
                                                boolean maxTransfer, boolean requireCompleteSets,
                                                CallbackInfoReturnable<Boolean> callbackInfo)
    {
        bbd$beginNetworkTransfer(player, inventorySlots);
    }

    @Unique
    private static void bbd$beginNetworkTransfer(Player player, List<Slot> inventorySlots)
    {
        for (Slot slot : inventorySlots)
        {
            if (slot instanceof NetworkStorageSlot networkSlot)
            {
                networkSlot.beginRecipeTransfer(player);
            }
        }
    }

    @Inject(method = "setItems", at = @At("RETURN"), remap = false)
    private static void bbd$finishLegacyTransfer(Player player, List<?> operations,
                                                  List<Slot> recipeSlots, List<Slot> inventorySlots,
                                                  boolean maxTransfer, boolean requireCompleteSets,
                                                  CallbackInfo callbackInfo)
    {
        bbd$finishNetworkTransfer(player, inventorySlots);
    }

    @Inject(method = "setItemsWithResult", at = @At("RETURN"), remap = false, require = 0)
    private static void bbd$finishModernTransfer(Player player, List<?> operations,
                                                 List<Slot> recipeSlots, List<Slot> inventorySlots,
                                                 boolean maxTransfer, boolean requireCompleteSets,
                                                 CallbackInfoReturnable<Boolean> callbackInfo)
    {
        bbd$finishNetworkTransfer(player, inventorySlots);
    }

    @Unique
    private static void bbd$finishNetworkTransfer(Player player, List<Slot> inventorySlots)
    {
        boolean changed = false;
        for (Slot slot : inventorySlots)
        {
            if (slot instanceof NetworkStorageSlot networkSlot)
            {
                changed |= networkSlot.endRecipeTransfer();
            }
        }
        if (changed && player instanceof ServerPlayer serverPlayer)
        {
            NetworkHandler.sendSnapshot(serverPlayer);
        }
    }
}
