package draylar.goml;

import draylar.goml.registry.GOMLBlocks;
import draylar.goml.registry.GOMLItems;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;

import java.util.ArrayList;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import java.util.List;

public final class RecipeTests {
    @GameTest
    public void allSurvivalRecipesCraftThroughRecipeManager(GameTestHelper h) {
        var level = h.getLevel();
        for (var item : survivalItems()) {
            var id = BuiltInRegistries.ITEM.getKey(item);
            var grid = sampleGrid(h, id, craftingRecipe(h, id));
            var match = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, grid, level);
            h.assertTrue(match.isPresent(), "normal crafting finds a match for " + id);
            var selected = match.orElseThrow();
            h.assertValueEqual(selected.id().identifier(), id, "normal crafting selects the intended recipe for " + id);
            var result = selected.value().assemble(grid);
            h.assertTrue(result.is(item) && result.getCount() == 1, "crafting produces one " + id + ", got " + result);
        }
        h.succeed();
    }

    @GameTest
    public void higherTierAnchorRecipesRequirePreviousTier(GameTestHelper h) {
        var tiers = List.of(GOMLBlocks.MAKESHIFT_CLAIM_ANCHOR.getSecond(), GOMLBlocks.REINFORCED_CLAIM_ANCHOR.getSecond(),
                GOMLBlocks.GLISTENING_CLAIM_ANCHOR.getSecond(), GOMLBlocks.CRYSTAL_CLAIM_ANCHOR.getSecond(),
                GOMLBlocks.EMERADIC_CLAIM_ANCHOR.getSecond(), GOMLBlocks.WITHERED_CLAIM_ANCHOR.getSecond());
        for (int i = 1; i < tiers.size(); i++) {
            var previous = tiers.get(i - 1);
            var id = BuiltInRegistries.ITEM.getKey(tiers.get(i));
            var recipe = craftingRecipe(h, id);
            h.assertTrue(recipe.placementInfo().ingredients().stream()
                            .anyMatch(ingredient -> ingredient.items().map(holder -> holder.value()).toList().equals(List.of(previous))),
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

    @GameTest
    public void survivalRecipesAreDiscoverableInRecipeBook(GameTestHelper h) {
        var level = h.getLevel();
        var unlockId = GetOffMyLawn.id("recipes/all_recipes");
        var advancement = level.getServer().getAdvancements().get(unlockId);
        h.assertTrue(advancement != null, "recipe unlock advancement is loaded: " + unlockId);
        var rewards = advancement.value().rewards().recipes();
        var expected = survivalItems().stream().map(item -> ResourceKey.create(Registries.RECIPE, BuiltInRegistries.ITEM.getKey(item))).toList();
        var missing = expected.stream().filter(id -> !rewards.contains(id)).toList();
        var dangling = rewards.stream().filter(id -> level.recipeAccess().byKey(id).isEmpty()).toList();
        h.assertTrue(missing.isEmpty() && dangling.isEmpty(), "missing recipe unlocks: " + missing + "; unknown recipe rewards: " + dangling);

        var player = h.makeMockServerPlayerInLevel();
        try {
            h.assertFalse(expected.stream().anyMatch(id -> player.getRecipeBook().contains(id)),
                    "the fresh player starts without the survival recipes");
            var bed = new ItemStack(Items.BED.white());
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

    private static CraftingRecipe craftingRecipe(GameTestHelper h, Identifier id) {
        var holder = h.getLevel().recipeAccess().byKey(ResourceKey.create(Registries.RECIPE, id));
        h.assertTrue(holder.isPresent(), "recipe loaded: " + id);
        var recipe = holder.orElseThrow().value();
        h.assertTrue(recipe instanceof CraftingRecipe, "crafting recipe: " + id);
        return (CraftingRecipe) recipe;
    }

    private static CraftingInput sampleGrid(GameTestHelper h, Identifier id, CraftingRecipe recipe) {
        var stacks = new ArrayList<ItemStack>();
        if (recipe instanceof ShapedRecipe shaped) {
            for (var ingredient : shaped.getIngredients()) {
                stacks.add(ingredient.map(RecipeTests::sampleItem).orElse(ItemStack.EMPTY));
            }
            return CraftingInput.of(shaped.getWidth(), shaped.getHeight(), stacks);
        }
        recipe.placementInfo().ingredients().forEach(ingredient -> stacks.add(sampleItem(ingredient)));
        h.assertTrue(recipe instanceof ShapelessRecipe && !stacks.isEmpty() && stacks.size() <= 9,
                "recipe supports a representative crafting grid: " + id);
        while (stacks.size() < 9) stacks.add(ItemStack.EMPTY);
        return CraftingInput.of(3, 3, stacks);
    }

    private static ItemStack sampleItem(net.minecraft.world.item.crafting.Ingredient ingredient) {
        return new ItemStack(ingredient.items().findFirst().orElseThrow());
    }
}
