package com.icebear67.jeimcp.mcp;

import com.google.gson.*;
import com.icebear67.jeimcp.jei.JeiRuntimeHolder;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

/**
 * Dispatches incoming JSON-RPC 2.0 messages to the appropriate handler and
 * returns a serialised JSON-RPC response string (or {@code null} for
 * notifications that require no response).
 *
 * <p>Supported methods:</p>
 * <ul>
 *   <li>{@code initialize} – returns server capabilities.</li>
 *   <li>{@code notifications/initialized} – acknowledged, no response.</li>
 *   <li>{@code ping} – simple liveness check.</li>
 *   <li>{@code tools/list} – lists the three exposed tools.</li>
 *   <li>{@code tools/call} – invokes a tool by name.</li>
 * </ul>
 */
public final class McpDispatcher {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().create();

    public static final String PROTOCOL_VERSION = "2024-11-05";
    public static final String SERVER_NAME = "jeimcp";
    public static final String SERVER_VERSION = "1.0.0";

    private McpDispatcher() {}

    /**
     * Processes one JSON-RPC 2.0 object and returns the serialised response, or
     * {@code null} if the message is a notification (no {@code id} field).
     */
    public static String dispatch(JsonObject request) {
        String jsonrpc = stringField(request, "jsonrpc");
        if (!"2.0".equals(jsonrpc)) {
            return errorResponse(JsonNull.INSTANCE, -32600, "Invalid Request: not JSON-RPC 2.0");
        }

        String method = stringField(request, "method");
        if (method == null) {
            return errorResponse(JsonNull.INSTANCE, -32600, "Invalid Request: missing method");
        }

        JsonElement id = request.get("id");
        boolean isNotification = (id == null || id.isJsonNull());

        // Notifications need no response
        if (isNotification) {
            LOGGER.debug("[JEI-MCP] notification: {}", method);
            return null;
        }

        JsonElement params = request.get("params");
        return switch (method) {
            case "initialize"  -> handleInitialize(id, params);
            case "ping"        -> successResponse(id, new JsonObject());
            case "tools/list"  -> handleToolsList(id);
            case "tools/call"  -> handleToolsCall(id, params);
            default            -> errorResponse(id, -32601, "Method not found: " + method);
        };
    }

    // -------------------------------------------------------------------------
    // Method handlers
    // -------------------------------------------------------------------------

    private static String handleInitialize(JsonElement id, JsonElement params) {
        JsonObject result = new JsonObject();
        result.addProperty("protocolVersion", PROTOCOL_VERSION);

        JsonObject capabilities = new JsonObject();
        // Advertise tool support
        JsonObject toolsCap = new JsonObject();
        toolsCap.addProperty("listChanged", false);
        capabilities.add("tools", toolsCap);
        result.add("capabilities", capabilities);

        JsonObject serverInfo = new JsonObject();
        serverInfo.addProperty("name", SERVER_NAME);
        serverInfo.addProperty("version", SERVER_VERSION);
        result.add("serverInfo", serverInfo);

        return successResponse(id, result);
    }

    private static String handleToolsList(JsonElement id) {
        JsonObject result = new JsonObject();
        JsonArray tools = new JsonArray();

        tools.add(buildTool(
                "search_recipes",
                "Search for Minecraft recipes tracked by JEI. "
                + "Filter by recipe category type and/or ingredient/output item. "
                + "Returns an array of matching recipes with their ingredients and outputs.",
                buildSearchRecipesSchema()
        ));

        tools.add(buildTool(
                "list_recipe_categories",
                "List all JEI recipe category identifiers. "
                + "Use the returned 'id' values as the 'type' parameter in search_recipes.",
                emptyObjectSchema()
        ));

        tools.add(buildTool(
                "get_item_recipes",
                "Get all recipes that involve a specific Minecraft item "
                + "as an ingredient, output, or catalyst.",
                buildGetItemRecipesSchema()
        ));

        result.add("tools", tools);
        return successResponse(id, result);
    }

    private static String handleToolsCall(JsonElement id, JsonElement params) {
        if (params == null || !params.isJsonObject()) {
            return errorResponse(id, -32602, "Invalid params: expected object");
        }

        JsonObject paramsObj = params.getAsJsonObject();
        String toolName = stringField(paramsObj, "name");
        if (toolName == null) {
            return errorResponse(id, -32602, "Invalid params: missing 'name'");
        }

        JsonElement argsEl = paramsObj.get("arguments");
        JsonObject args = (argsEl != null && argsEl.isJsonObject())
                ? argsEl.getAsJsonObject()
                : new JsonObject();

        if (!JeiRuntimeHolder.isAvailable()) {
            return toolErrorResponse(id,
                    "JEI runtime is not available. "
                    + "Make sure JEI is installed and a world is loaded.");
        }

        try {
            JsonArray content = switch (toolName) {
                case "search_recipes"        -> RecipeSearcher.searchRecipes(args);
                case "list_recipe_categories" -> RecipeSearcher.listCategories();
                case "get_item_recipes"      -> RecipeSearcher.getItemRecipes(args);
                default -> null;
            };

            if (content == null) {
                return errorResponse(id, -32601, "Unknown tool: " + toolName);
            }

            JsonObject result = new JsonObject();
            result.add("content", content);
            return successResponse(id, result);

        } catch (Exception e) {
            LOGGER.error("[JEI-MCP] Error executing tool '{}'", toolName, e);
            return toolErrorResponse(id, "Error executing tool '" + toolName + "': " + e.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // Schema builders
    // -------------------------------------------------------------------------

    private static JsonObject buildSearchRecipesSchema() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");

        JsonObject props = new JsonObject();

        JsonObject typeProp = new JsonObject();
        typeProp.addProperty("type", "string");
        typeProp.addProperty("description",
                "Recipe category type ID (e.g. 'minecraft:crafting', 'minecraft:smelting'). "
                + "Call list_recipe_categories to discover all available types. "
                + "If omitted, all categories are searched.");
        props.add("type", typeProp);

        JsonObject ingProp = new JsonObject();
        ingProp.addProperty("type", "string");
        ingProp.addProperty("description",
                "Namespaced item ID to use as ingredient filter (e.g. 'minecraft:oak_log'). "
                + "Only recipes that consume this item are returned.");
        props.add("ingredient", ingProp);

        JsonObject outProp = new JsonObject();
        outProp.addProperty("type", "string");
        outProp.addProperty("description",
                "Namespaced item ID to use as output filter (e.g. 'minecraft:oak_planks'). "
                + "Only recipes that produce this item are returned.");
        props.add("output", outProp);

        schema.add("properties", props);
        return schema;
    }

    private static JsonObject buildGetItemRecipesSchema() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");

        JsonObject props = new JsonObject();

        JsonObject itemProp = new JsonObject();
        itemProp.addProperty("type", "string");
        itemProp.addProperty("description",
                "Namespaced Minecraft item ID (e.g. 'minecraft:diamond').");
        props.add("item", itemProp);

        JsonObject roleProp = new JsonObject();
        roleProp.addProperty("type", "string");
        JsonArray roleEnum = new JsonArray();
        roleEnum.add("input");
        roleEnum.add("output");
        roleEnum.add("catalyst");
        roleProp.add("enum", roleEnum);
        roleProp.addProperty("description",
                "Role of the item in the recipe. Defaults to 'input'.");
        props.add("role", roleProp);

        schema.add("properties", props);

        JsonArray required = new JsonArray();
        required.add("item");
        schema.add("required", required);

        return schema;
    }

    private static JsonObject emptyObjectSchema() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", new JsonObject());
        return schema;
    }

    private static JsonObject buildTool(String name, String description, JsonObject inputSchema) {
        JsonObject tool = new JsonObject();
        tool.addProperty("name", name);
        tool.addProperty("description", description);
        tool.add("inputSchema", inputSchema);
        return tool;
    }

    // -------------------------------------------------------------------------
    // Response helpers
    // -------------------------------------------------------------------------

    static String successResponse(JsonElement id, JsonObject result) {
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.add("id", id);
        response.add("result", result);
        return GSON.toJson(response);
    }

    static String errorResponse(JsonElement id, int code, String message) {
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.add("id", id != null ? id : JsonNull.INSTANCE);
        JsonObject error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", message);
        response.add("error", error);
        return GSON.toJson(response);
    }

    private static String toolErrorResponse(JsonElement id, String message) {
        JsonObject result = new JsonObject();
        JsonArray content = new JsonArray();
        JsonObject textContent = new JsonObject();
        textContent.addProperty("type", "text");
        textContent.addProperty("text", message);
        content.add(textContent);
        result.add("content", content);
        result.addProperty("isError", true);
        return successResponse(id, result);
    }

    // -------------------------------------------------------------------------
    // Misc helpers
    // -------------------------------------------------------------------------

    private static String stringField(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        return (el != null && el.isJsonPrimitive()) ? el.getAsString() : null;
    }
}
