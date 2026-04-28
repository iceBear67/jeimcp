# JEI MCP – Recipe API for AI Assistants

A **Minecraft 1.21.1 NeoForge** client-side mod that exposes [JEI (Just Enough Items)](https://github.com/mezz/JustEnoughItems) recipe data through an HTTP server implementing the [Model Context Protocol (MCP)](https://spec.modelcontextprotocol.io/).

AI assistants (Claude, GPT, etc.) and other MCP clients can connect to the server and query live in-game recipe information, including recipes added by other mods.

---

## How it works

```
Minecraft client  ──JEI plugin──▶  JeiRuntimeHolder (in-memory)
                                           │
HTTP GET /sse   ◀──────────────────  McpServer (127.0.0.1:8080)
HTTP POST /messages ───────────────▶  McpDispatcher → RecipeSearcher
```

1. When a world is loaded the JEI plugin captures the `IJeiRuntime`.
2. A lightweight HTTP server starts on client setup (port `8080` by default).
3. MCP clients connect to `GET /sse` and receive a session endpoint via a Server-Sent Events `endpoint` event.
4. The client sends JSON-RPC 2.0 requests to `POST /messages?sessionId=<id>`.
5. Responses are pushed back over SSE as `message` events.

---

## Requirements

| Dependency | Version |
|------------|---------|
| Minecraft  | 1.21.1  |
| NeoForge   | 21.1.x  |
| JEI        | 19.21.x (NeoForge) |
| Java       | 21+     |

---

## Building

```bash
./gradlew build
```

The compiled jar is placed in `build/libs/`.

---

## Configuration

| JVM system property | Default | Description |
|---------------------|---------|-------------|
| `-Djeimcp.port=N`   | `8080`  | HTTP port   |

Set it in your launcher's JVM arguments, e.g. `-Djeimcp.port=9090`.

---

## MCP Tools

### `list_recipe_categories`
Lists all JEI recipe category identifiers available in the current game instance.

**Example response (truncated):**
```json
[
  {"id": "minecraft:crafting",  "recipeClass": "RecipeHolder"},
  {"id": "minecraft:smelting",  "recipeClass": "RecipeHolder"},
  {"id": "minecraft:blasting",  "recipeClass": "RecipeHolder"}
]
```

---

### `search_recipes`
Searches recipes, optionally filtered by category and/or ingredient/output item.

**Parameters:**

| Name         | Type   | Required | Description |
|--------------|--------|----------|-------------|
| `type`       | string | No       | Recipe category ID (from `list_recipe_categories`). Omit to search all categories. |
| `ingredient` | string | No       | Namespaced item ID consumed by the recipe (e.g. `minecraft:oak_log`). |
| `output`     | string | No       | Namespaced item ID produced by the recipe (e.g. `minecraft:oak_planks`). |

**Example – all crafting recipes that output oak planks:**
```json
{
  "type": "minecraft:crafting",
  "output": "minecraft:oak_planks"
}
```

**Example response (single recipe):**
```json
[
  {
    "category": "minecraft:crafting",
    "id": "minecraft:oak_planks",
    "type": "minecraft:crafting_shapeless",
    "ingredients": [["minecraft:oak_log"]],
    "output": {"id": "minecraft:oak_planks", "count": 4}
  }
]
```

---

### `get_item_recipes`
Retrieves all recipes that involve a specific item in a given role.

**Parameters:**

| Name   | Type   | Required | Description |
|--------|--------|----------|-------------|
| `item` | string | Yes      | Namespaced item ID (e.g. `minecraft:diamond`). |
| `role` | string | No       | `"input"` (default), `"output"`, or `"catalyst"`. |

---

## Connecting an MCP client

Point your MCP client's SSE URL to:

```
http://127.0.0.1:8080/sse
```

The server will immediately send an `endpoint` event:

```
event: endpoint
data: /messages?sessionId=<uuid>
```

Then send your `initialize` request to `http://127.0.0.1:8080/messages?sessionId=<uuid>`.

### Quick curl test

```bash
# 1. Open SSE stream (keep running in background)
curl -N http://127.0.0.1:8080/sse &

# 2. Copy the sessionId from the endpoint event, then:
SESSION=<paste-session-id>

# 3. Initialize
curl -s -X POST "http://127.0.0.1:8080/messages?sessionId=$SESSION" \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"test","version":"1.0"}}}'

# 4. List tools
curl -s -X POST "http://127.0.0.1:8080/messages?sessionId=$SESSION" \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list"}'

# 5. Search recipes
curl -s -X POST "http://127.0.0.1:8080/messages?sessionId=$SESSION" \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"search_recipes","arguments":{"type":"minecraft:crafting","output":"minecraft:stick"}}}'
```

All responses arrive on the SSE stream as `message` events.

---

## License

MIT
