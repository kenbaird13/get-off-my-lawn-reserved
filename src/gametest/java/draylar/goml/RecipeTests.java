package draylar.goml;

import draylar.goml.registry.GOMLBlocks;
import draylar.goml.registry.GOMLItems;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class RecipeTests implements FabricGameTest {
    @GameTest(template = EMPTY_STRUCTURE)
    public void allSurvivalRecipesCraftThroughRecipeManager(GameTestHelper h) {
        var level = h.getLevel();
        for (var item : survivalItems()) {
            var id = BuiltInRegistries.ITEM.getKey(item);
            var grid = sampleGrid(h, id, craftingRecipe(h, id));
            var match = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, level);
            h.assertTrue(match.isPresent(), "normal crafting finds a match for " + id);
            var selected = match.orElseThrow();
            h.assertValueEqual(selected.id(), id, "normal crafting selects the intended recipe for " + id);
            var result = selected.value().assemble(grid, level.registryAccess());
            h.assertTrue(result.is(item) && result.getCount() == 1, "crafting produces one " + id + ", got " + result);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void higherTierAnchorRecipesRequirePreviousTier(GameTestHelper h) {
        var tiers = List.of(GOMLBlocks.MAKESHIFT_CLAIM_ANCHOR.getSecond(), GOMLBlocks.REINFORCED_CLAIM_ANCHOR.getSecond(),
                GOMLBlocks.GLISTENING_CLAIM_ANCHOR.getSecond(), GOMLBlocks.CRYSTAL_CLAIM_ANCHOR.getSecond(),
                GOMLBlocks.EMERADIC_CLAIM_ANCHOR.getSecond(), GOMLBlocks.WITHERED_CLAIM_ANCHOR.getSecond());
        for (int i = 1; i < tiers.size(); i++) {
            var previous = tiers.get(i - 1);
            var id = BuiltInRegistries.ITEM.getKey(tiers.get(i));
            var recipe = craftingRecipe(h, id);
            h.assertTrue(recipe.getIngredients().stream().filter(ingredient -> !ingredient.isEmpty())
                            .map(ingredient -> ingredient.getItems())
                            .anyMatch(choices -> choices.length > 0 && Arrays.stream(choices).allMatch(stack -> stack.is(previous))),
                    id + " must require " + BuiltInRegistries.ITEM.getKey(previous) + " without alternatives");

            var valid = sampleGrid(h, id, recipe);
            h.assertTrue(recipe.matches(valid, h.getLevel()), "baseline grid matches " + id);
            var withoutPrevious = valid.items().stream()
                    .map(stack -> stack.is(previous) ? new ItemStack(Items.STICK) : stack).toList();
            h.assertFalse(recipe.matches(CraftingInput.of(valid.width(), valid.height(), withoutPrevious), h.getLevel()),
                    id + " must reject a grid without the previous-tier anchor");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void survivalRecipesAreDiscoverableInRecipeBook(GameTestHelper h) {
        var level = h.getLevel();
        var unlockId = GetOffMyLawn.id("recipes/all_recipes");
        var advancement = level.getServer().getAdvancements().get(unlockId);
        h.assertTrue(advancement != null, "recipe unlock advancement is loaded: " + unlockId);
        var rewards = advancement.value().rewards().recipes();
        var expected = survivalItems().stream().map(BuiltInRegistries.ITEM::getKey).toList();
        var missing = expected.stream().filter(id -> !rewards.contains(id)).toList();
        var dangling = rewards.stream().filter(id -> level.getRecipeManager().byKey(id).isEmpty()).toList();
        h.assertTrue(missing.isEmpty() && dangling.isEmpty(), "missing recipe unlocks: " + missing + "; unknown recipe rewards: " + dangling);

        var player = h.makeMockServerPlayerInLevel();
        try {
            h.assertFalse(expected.stream().anyMatch(id -> player.getRecipeBook().contains(id)),
                    "the fresh player starts without the survival recipes");
            var bed = new ItemStack(Items.WHITE_BED);
            player.getInventory().setItem(0, bed);
            CriteriaTriggers.INVENTORY_CHANGED.trigger(player, player.getInventory(), bed);
            var locked = expected.stream().filter(id -> !player.getRecipeBook().contains(id)).toList();
            h.assertTrue(locked.isEmpty(), "bed inventory trigger unlocks every survival recipe; still locked: " + locked);
        } finally {
            player.discard();
        }
        h.succeed();
    }

    private static List<Item> survivalItems() {
        var craftable = new ArrayList<Item>();
        GOMLBlocks.ANCHORS.stream().filter(block -> block != GOMLBlocks.ADMIN_CLAIM_ANCHOR.getFirst())
                .forEach(block -> craftable.add(block.asItem()));
        GOMLBlocks.AUGMENTS.forEach(block -> craftable.add(block.asItem()));
        craftable.addAll(GOMLItems.BASE_ITEMS);
        return craftable;
    }

    private static CraftingRecipe craftingRecipe(GameTestHelper h, ResourceLocation id) {
        var holder = h.getLevel().getRecipeManager().byKey(id);
        h.assertTrue(holder.isPresent(), "recipe loaded: " + id);
        var recipe = holder.orElseThrow().value();
        h.assertTrue(recipe instanceof CraftingRecipe, "crafting recipe: " + id);
        return (CraftingRecipe) recipe;
    }

    private static CraftingInput sampleGrid(GameTestHelper h, ResourceLocation id, CraftingRecipe recipe) {
        var stacks = new ArrayList<ItemStack>();
        for (var ingredient : recipe.getIngredients()) {
            if (ingredient.isEmpty()) {
                stacks.add(ItemStack.EMPTY);
            } else {
                var matching = ingredient.getItems();
                h.assertTrue(matching.length > 0, "ingredient resolves to registered items: " + id);
                stacks.add(matching[0].copy());
            }
        }
        if (recipe instanceof ShapedRecipe shaped) {
            return CraftingInput.of(shaped.getWidth(), shaped.getHeight(), stacks);
        }
        h.assertTrue(recipe instanceof ShapelessRecipe && !stacks.isEmpty() && stacks.size() <= 9,
                "recipe supports a representative crafting grid: " + id);
        while (stacks.size() < 9) stacks.add(ItemStack.EMPTY);
        return CraftingInput.of(3, 3, stacks);
    }
}
