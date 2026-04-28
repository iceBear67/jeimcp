package com.icebear67.jeimcp.mcp;

import com.google.gson.*;
import com.icebear67.jeimcp.jei.JeiRuntimeHolder;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;
import mezz.jei.api.ingredients.VanillaTypes;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IRecipeLookup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.runtime.IJeiRuntime;
import mezz.jei.api.runtime.IRecipeManager;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;

/**
 * Performs recipe searches against the JEI runtime and serialises the results
 * to JSON arrays suitable for returning as MCP tool content.
 *
 * <p>Three public entry points are exposed:</p>
 * <ul>
 *   <li>{@link #searchRecipes(JsonObject)} – filter by category type and/or
 *       ingredient/output item.</li>
 *   <li>{@link #listCategories()} – enumerate every JEI recipe category.</li>
 *   <li>{@link #getItemRecipes(JsonObject)} – find all recipes that involve a
 *       given item in the requested role.</li>
 * </ul>
 */
public final class RecipeSearcher {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().create();

    private RecipeSearcher() {}

    // =========================================================================
    // Public API
    // =========================================================================

    /**
     * Searches recipes filtered by optional {@code type}, {@code ingredient},
     * and/or {@code output} fields in {@code args}.
     */
    public static JsonArray searchRecipes(JsonObject args) {
        IJeiRuntime runtime = JeiRuntimeHolder.getRuntime();
        if (runtime == null) return unavailableMessage();

        IRecipeManager recipeManager = runtime.getRecipeManager();
        String typeFilter       = stringArg(args, "type");
        String ingredientFilter = stringArg(args, "ingredient");
        String outputFilter     = stringArg(args, "output");

        List<RecipeType<?>> types = recipeManager.getRecipeTypes();

        // Optionally restrict to a single category
        if (typeFilter != null && !typeFilter.isBlank()) {
            ResourceLocation typeRL = ResourceLocation.tryParse(typeFilter);
            if (typeRL != null) {
                types = types.stream()
                        .filter(rt -> rt.getUid().equals(typeRL))
                        .toList();
            }
        }

        JsonArray results = new JsonArray();
        for (RecipeType<?> recipeType : types) {
            for (Object recipe : recipesForType(runtime, recipeType, ingredientFilter, outputFilter)) {
                JsonObject json = serializeRecipe(recipeType, recipe);
                if (json != null) results.add(json);
            }
        }

        return wrapText(GSON.toJson(results));
    }

    /** Lists every registered JEI recipe category. */
    public static JsonArray listCategories() {
        IJeiRuntime runtime = JeiRuntimeHolder.getRuntime();
        if (runtime == null) return unavailableMessage();

        JsonArray categories = new JsonArray();
        for (RecipeType<?> type : runtime.getRecipeManager().getRecipeTypes()) {
            JsonObject cat = new JsonObject();
            cat.addProperty("id",          type.getUid().toString());
            cat.addProperty("recipeClass", type.getRecipeClass().getSimpleName());
            categories.add(cat);
        }

        return wrapText(GSON.toJson(categories));
    }

    /**
     * Finds all recipes that involve {@code args.item} in the role described by
     * {@code args.role} (defaults to {@code "input"}).
     */
    public static JsonArray getItemRecipes(JsonObject args) {
        IJeiRuntime runtime = JeiRuntimeHolder.getRuntime();
        if (runtime == null) return unavailableMessage();

        String itemId = stringArg(args, "item");
        if (itemId == null || itemId.isBlank()) {
            return wrapText("Missing required argument: item");
        }

        ItemStack stack = resolveItem(itemId);
        if (stack.isEmpty()) {
            return wrapText("Unknown item: " + itemId);
        }

        RecipeIngredientRole role = parseRole(stringArg(args, "role"));
        IFocus<ItemStack> focus = runtime.getJeiHelpers()
                .getFocusFactory()
                .createFocus(role, VanillaTypes.ITEM_STACK, stack);

        IRecipeManager recipeManager = runtime.getRecipeManager();
        JsonArray results = new JsonArray();

        for (RecipeType<?> recipeType : recipeManager.getRecipeTypes()) {
            for (Object recipe : recipesWithFocus(recipeManager, recipeType, focus)) {
                JsonObject json = serializeRecipe(recipeType, recipe);
                if (json != null) results.add(json);
            }
        }

        return wrapText(GSON.toJson(results));
    }

    // =========================================================================
    // Recipe lookup helpers
    // =========================================================================

    @SuppressWarnings("unchecked")
    private static <T> List<T> recipesForType(IJeiRuntime runtime,
                                               RecipeType<T> recipeType,
                                               String ingredientFilter,
                                               String outputFilter) {
        try {
            IRecipeLookup<T> lookup = runtime.getRecipeManager()
                    .createRecipeLookup(recipeType);

            if (ingredientFilter != null && !ingredientFilter.isBlank()) {
                ItemStack stack = resolveItem(ingredientFilter);
                if (!stack.isEmpty()) {
                    IFocus<ItemStack> focus = runtime.getJeiHelpers()
                            .getFocusFactory()
                            .createFocus(RecipeIngredientRole.INPUT,
                                         VanillaTypes.ITEM_STACK, stack);
                    lookup = lookup.limitFocus(List.of(focus));
                }
            }

            if (outputFilter != null && !outputFilter.isBlank()) {
                ItemStack stack = resolveItem(outputFilter);
                if (!stack.isEmpty()) {
                    IFocus<ItemStack> focus = runtime.getJeiHelpers()
                            .getFocusFactory()
                            .createFocus(RecipeIngredientRole.OUTPUT,
                                         VanillaTypes.ITEM_STACK, stack);
                    lookup = lookup.limitFocus(List.of(focus));
                }
            }

            return lookup.get().toList();
        } catch (Exception e) {
            LOGGER.debug("[JEI-MCP] Could not query recipes for category {}: {}",
                    recipeType.getUid(), e.getMessage());
            return List.of();
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> recipesWithFocus(IRecipeManager recipeManager,
                                                 RecipeType<T> recipeType,
                                                 IFocus<?> focus) {
        try {
            return recipeManager.createRecipeLookup(recipeType)
                    .limitFocus(List.of((IFocus<T>) focus))
                    .get()
                    .toList();
        } catch (Exception e) {
            LOGGER.debug("[JEI-MCP] Focus lookup failed for category {}: {}",
                    recipeType.getUid(), e.getMessage());
            return List.of();
        }
    }

    // =========================================================================
    // Serialisation
    // =========================================================================

    private static JsonObject serializeRecipe(RecipeType<?> recipeType, Object recipe) {
        JsonObject obj = new JsonObject();
        obj.addProperty("category", recipeType.getUid().toString());

        if (recipe instanceof RecipeHolder<?> holder) {
            obj.addProperty("id", holder.id().toString());
            appendMcRecipeFields(obj, holder.value());
        } else {
            // Non-vanilla recipe (e.g. from a third-party mod's JEI integration)
            obj.addProperty("recipeClass", recipe.getClass().getName());
        }

        return obj;
    }

    private static void appendMcRecipeFields(JsonObject obj, Recipe<?> recipe) {
        // Recipe serializer type (e.g. "minecraft:crafting_shaped")
        ResourceLocation serializerKey =
                BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer());
        if (serializerKey != null) {
            obj.addProperty("type", serializerKey.toString());
        }

        // Ingredients
        List<Ingredient> ingredients = recipe.getIngredients();
        if (!ingredients.isEmpty()) {
            JsonArray arr = new JsonArray();
            for (Ingredient ing : ingredients) {
                arr.add(serializeIngredient(ing));
            }
            obj.add("ingredients", arr);
        }

        // Output item (best-effort – some modded recipes may not implement this)
        try {
            RegistryAccess regAccess = JeiRuntimeHolder.getRegistryAccess();
            if (regAccess != null) {
                ItemStack result = recipe.getResultItem(regAccess);
                if (!result.isEmpty()) {
                    obj.add("output", serializeItemStack(result));
                }
            }
        } catch (Exception e) {
            LOGGER.debug("[JEI-MCP] getResultItem failed: {}", e.getMessage());
        }
    }

    /**
     * Serialises an {@link Ingredient} using its codec; falls back to listing
     * matching item IDs if codec encoding fails.
     */
    private static JsonElement serializeIngredient(Ingredient ingredient) {
        try {
            return Ingredient.CODEC
                    .encodeStart(JsonOps.INSTANCE, ingredient)
                    .getOrThrow();
        } catch (Exception e) {
            // Fallback: collect matching item IDs
            JsonArray items = new JsonArray();
            for (ItemStack stack : ingredient.getItems()) {
                ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
                if (key != null) items.add(key.toString());
            }
            return items;
        }
    }

    private static JsonObject serializeItemStack(ItemStack stack) {
        JsonObject obj = new JsonObject();
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        obj.addProperty("id", key != null ? key.toString() : "unknown");
        if (stack.getCount() != 1) {
            obj.addProperty("count", stack.getCount());
        }
        return obj;
    }

    // =========================================================================
    // Misc helpers
    // =========================================================================

    private static ItemStack resolveItem(String itemId) {
        ResourceLocation rl = ResourceLocation.tryParse(itemId);
        if (rl == null) return ItemStack.EMPTY;
        Optional<Item> item = BuiltInRegistries.ITEM.getOptional(rl);
        return item.map(ItemStack::new).orElse(ItemStack.EMPTY);
    }

    private static RecipeIngredientRole parseRole(String role) {
        if ("output".equalsIgnoreCase(role))   return RecipeIngredientRole.OUTPUT;
        if ("catalyst".equalsIgnoreCase(role)) return RecipeIngredientRole.CATALYST;
        return RecipeIngredientRole.INPUT;
    }

    private static String stringArg(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        return (el != null && el.isJsonPrimitive()) ? el.getAsString() : null;
    }

    /** Wraps a text string in an MCP tool-content array ({@code [{type:"text", text:"..."}]}). */
    static JsonArray wrapText(String text) {
        JsonArray content = new JsonArray();
        JsonObject item = new JsonObject();
        item.addProperty("type", "text");
        item.addProperty("text", text);
        content.add(item);
        return content;
    }

    private static JsonArray unavailableMessage() {
        return wrapText("JEI runtime not available – make sure JEI is installed and a world is loaded.");
    }
}
