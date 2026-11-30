package net.xuwu.betterae2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.xuwu.betterae2.compat.ItemStackKey;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IRecipeTransferInfo;
import mezz.jei.common.network.IConnectionToServer;
import mezz.jei.common.network.packets.PlayToServerPacket;
import mezz.jei.common.transfer.TransferOperation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.xuwu.betterae2.NetworkHandler;
import net.xuwu.betterae2.client.ClientStorageState;
import net.xuwu.betterae2.common.NetworkStorageMenuAccess;
import net.xuwu.betterae2.common.NetworkStorageSlot;
import net.xuwu.betterae2.common.RecipeFill;
import net.xuwu.betterae2.common.StorageEntry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Adds every network entry to standard JEI recipe detection and transfer. */
@Pseudo
@Mixin(targets = "mezz.jei.library.transfer.BasicRecipeTransferHandler", remap = false)
public abstract class JeiBasicRecipeTransferHandlerMixin
{
    @Unique
    private final List<NetworkStorageSlot> bbd$temporaryNetworkSlots = new ArrayList<>();

    @Unique
    private AbstractContainerMenu bbd$temporaryNetworkMenu;

    @Unique
    private boolean bbd$maxTransfer;

    @Unique
    private boolean bbd$requireCompleteSets;

    @Unique
    private Object bbd$recipeTransferContext;

    @Unique
    private Collection<TransferOperation> bbd$operations = List.of();

    @Inject(
            method = "transferRecipe(Lnet/minecraft/world/inventory/AbstractContainerMenu;Ljava/lang/Object;"
                    + "Lmezz/jei/api/gui/ingredient/IRecipeSlotsView;Lnet/minecraft/world/entity/player/Player;ZZ)"
                    + "Lmezz/jei/api/recipe/transfer/IRecipeTransferError;",
            at = @At("HEAD"), remap = false, require = 0
    )
    private void bbd$startLegacyTransfer(AbstractContainerMenu menu, Object recipe, IRecipeSlotsView recipeSlots,
                                         Player player, boolean maxTransfer, boolean doTransfer,
                                         CallbackInfoReturnable<IRecipeTransferError> callbackInfo)
    {
        bbd$recipeTransferContext = null;
        bbd$maxTransfer = maxTransfer;
    }

    @Inject(method = "transferRecipeInternal", at = @At("HEAD"), remap = false, require = 0)
    private void bbd$startModernTransfer(AbstractContainerMenu menu, Object recipe, IRecipeSlotsView recipeSlots,
                                         Player player, boolean maxTransfer, boolean doTransfer,
                                         @Coerce Object transferContext,
                                         CallbackInfoReturnable<IRecipeTransferError> callbackInfo)
    {
        bbd$recipeTransferContext = transferContext;
        bbd$maxTransfer = maxTransfer;
    }

    @Redirect(
            method = {"transferRecipe", "transferRecipeInternal"},
            at = @At(value = "INVOKE", target = "Lmezz/jei/api/recipe/transfer/IRecipeTransferInfo;"
                    + "getInventorySlots(Lnet/minecraft/world/inventory/AbstractContainerMenu;"
                    + "Ljava/lang/Object;)Ljava/util/List;", remap = false),
            remap = false
    )
    private List<Slot> bbd$includeNetworkIngredientSlots(
            IRecipeTransferInfo<AbstractContainerMenu, Object> info, AbstractContainerMenu menu, Object recipe)
    {
        bbd$removeTemporaryNetworkSlots();
        List<Slot> inventory = info.getInventorySlots(menu, recipe);
        if (!ClientStorageState.available() || ClientStorageState.isSidebarHidden()
                || !(menu instanceof NetworkStorageMenuAccess access) || access.bbd$isSidebarExcluded())
        {
            return inventory;
        }

        List<Slot> result = new ArrayList<>(inventory);
        Set<ItemStackKey> representedKeys = new HashSet<>();
        for (NetworkStorageSlot slot : access.bbd$getNetworkSlots())
        {
            if (slot.isActive() && slot.hasItem() && slot.getKey() != null)
            {
                representedKeys.add(slot.getKey());
                if (!result.contains(slot))
                {
                    result.add(slot);
                }
            }
        }

        List<StorageEntry> entries = ClientStorageState.entries();
        for (int entryIndex = 0; entryIndex < entries.size(); entryIndex++)
        {
            StorageEntry entry = entries.get(entryIndex);
            if (entry == null || entry.amount() <= 0L || entry.stack().isEmpty())
            {
                continue;
            }

            ItemStackKey key = new ItemStackKey(entry.stack());
            if (!representedKeys.add(key))
            {
                continue;
            }

            NetworkStorageSlot slot = new NetworkStorageSlot(menu, entryIndex, 0, 0);
            slot.update(entryIndex, key, entry.amount(), true);
            // JEI checks that source indices exist in the menu, even during a preview.
            bbd$temporaryNetworkMenu = menu;
            access.bbd$addNetworkSlot(slot);
            bbd$temporaryNetworkSlots.add(slot);
            result.add(slot);
        }
        if (!bbd$temporaryNetworkSlots.isEmpty())
        {
            bbd$requireCompleteSets = info.requireCompleteSets(menu, recipe);
        }
        return result;
    }

    @Inject(method = {"transferRecipe", "transferRecipeInternal"}, at = @At("RETURN"), remap = false, require = 0)
    private void bbd$finishTransfer(CallbackInfoReturnable<IRecipeTransferError> callbackInfo)
    {
        bbd$removeTemporaryNetworkSlots();
        bbd$operations = List.of();
        bbd$recipeTransferContext = null;
    }

    // Read the plan before JEI chooses a packet format or expands counted operations for an old server.
    @ModifyArg(
            method = {"transferRecipe", "transferRecipeInternal"},
            at = @At(value = "INVOKE", target = "Lmezz/jei/common/transfer/RecipeTransferUtil;"
                    + "validateSlots(Lnet/minecraft/world/entity/player/Player;Ljava/util/Collection;"
                    + "Ljava/util/Collection;Ljava/util/Collection;)Z", remap = false),
            index = 1, remap = false
    )
    private Collection<TransferOperation> bbd$captureTransferOperations(Collection<TransferOperation> operations)
    {
        if (bbd$temporaryNetworkMenu != null)
        {
            bbd$operations = operations;
        }
        return operations;
    }

    @WrapOperation(
            method = {"transferRecipe", "transferRecipeInternal"},
            at = @At(value = "INVOKE", target = "Lmezz/jei/common/network/IConnectionToServer;"
                    + "sendPacketToServer(Lmezz/jei/common/network/packets/PlayToServerPacket;)V", remap = false),
            remap = false
    )
    private void bbd$sendLegacyTransfer(IConnectionToServer connection, PlayToServerPacket<?> packet,
                                        Operation<Void> original)
    {
        if (bbd$temporaryNetworkMenu == null)
        {
            original.call(connection, packet);
            return;
        }
        bbd$sendNetworkTransfer();
    }

    @Inject(method = "sendTransferWithResult", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void bbd$sendModernTransfer(CallbackInfo callbackInfo)
    {
        if (bbd$temporaryNetworkMenu != null)
        {
            // The native packet would contain temporary client-only slot IDs. Intercept it
            // before JEI registers a pending response for a packet it won't get to send.
            callbackInfo.cancel();
            bbd$sendNetworkTransfer();
        }
    }

    @Unique
    private void bbd$sendNetworkTransfer()
    {
        Map<Integer, RecipeFill> fills = new LinkedHashMap<>();
        for (TransferOperation operation : bbd$operations)
        {
            int sourceId = operation.inventorySlotId();
            if (sourceId < 0 || sourceId >= bbd$temporaryNetworkMenu.slots.size())
            {
                bbd$completeRecipeTransferContext(false);
                return;
            }

            ItemStack source = bbd$temporaryNetworkMenu.slots.get(sourceId).getItem().copy();
            if (source.isEmpty())
            {
                bbd$completeRecipeTransferContext(false);
                return;
            }

            source.setCount(1);
            int targetId = operation.craftingSlotId();
            int amount = bbd$getOperationCount(operation);
            RecipeFill previous = fills.get(targetId);
            if (previous != null)
            {
                if (!new ItemStackKey(previous.stack()).equals(new ItemStackKey(source)))
                {
                    bbd$completeRecipeTransferContext(false);
                    return;
                }
                amount += previous.amount();
            }
            fills.put(targetId, new RecipeFill(targetId, source, amount));
        }

        if (!fills.isEmpty())
        {
            NetworkHandler.fillRecipe(List.copyOf(fills.values()), bbd$maxTransfer, bbd$requireCompleteSets);
        }
        bbd$completeRecipeTransferContext(!fills.isEmpty());
    }

    @Unique
    private static int bbd$getOperationCount(TransferOperation operation)
    {
        try
        {
            return operation.count();
        }
        catch (NoSuchMethodError ignored)
        {
            // Original JEI transfer operations always represented one item.
            return 1;
        }
    }

    @Unique
    private void bbd$removeTemporaryNetworkSlots()
    {
        if (bbd$temporaryNetworkMenu == null)
        {
            return;
        }

        if (bbd$temporaryNetworkMenu instanceof NetworkStorageMenuAccess access)
        {
            for (NetworkStorageSlot slot : bbd$temporaryNetworkSlots)
            {
                access.bbd$removeNetworkSlot(slot);
            }
        }
        bbd$temporaryNetworkSlots.clear();
        bbd$temporaryNetworkMenu = null;
    }

    @Unique
    @SuppressWarnings({"rawtypes", "unchecked"})
    private void bbd$completeRecipeTransferContext(boolean dispatched)
    {
        Object context = bbd$recipeTransferContext;
        if (context == null)
        {
            return;
        }
        try
        {
            ClassLoader classLoader = context.getClass().getClassLoader();
            Class<?> contextType = Class.forName(
                    "mezz.jei.api.recipe.transfer.IRecipeTransferContext", false, classLoader);
            Class<?> resultType = Class.forName(
                    "mezz.jei.api.recipe.transfer.RecipeTransferResult", false, classLoader);
            Object result = Enum.valueOf((Class<? extends Enum>) resultType, dispatched ? "SUCCESS" : "REJECTED");
            contextType.getMethod("completeRecipeTransfer", resultType).invoke(context, result);
        }
        catch (ReflectiveOperationException | LinkageError | IllegalArgumentException ignored)
        {
            // This callback is optional; the JEI packet path still handles versions without this API.
        }
    }
}
