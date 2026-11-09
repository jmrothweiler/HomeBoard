package org.rothweiler.homeboard.core

/* Client for the Nextcloud Cookbook app (apps/cookbook), plus ingredient parsing. */

/** What the recipe editor works with. Times are minutes; ingredients and steps are one per line. */
data class RecipeDraft(
    val name: String, val description: String, val category: String, val keywords: String, val servings: String,
    val prepMinutes: Int?, val cookMinutes: Int?, val ingredients: List<String>, val steps: List<String>,
    val image: String, val url: String,
)

data class RecipeStub(val id: String, val name: String, val category: String?, val keywords: List<String>)

data class Recipe(
    val id: String,
    val name: String,
    val ingredients: List<String>,
    val steps: List<String>,
    val minutes: Int?,
    val servings: String?,
    val category: String?,
    val keywords: List<String>,
    val url: String?,
)

class Cookbook(private val http: Http, baseUrl: String) {
    private val api = baseUrl.trimEnd('/') + "/index.php/apps/cookbook/api/v1"

    private fun get(path: String, what: String): String {
        val r = http.execute("GET", api + path, mapOf("Accept" to "application/json"))
        when (r.code) {
            in 200..299 -> return r.body
            401 -> throw DavException("Nextcloud rejected the app password while $what.", 401)
            404 -> throw DavException("The Cookbook app isn't installed or turned on in Nextcloud. " +
                "An admin can add it under Apps → search \"Cookbook\".", 404)
            else -> throw DavException("Cookbook answered ${r.code} while $what.", r.code)
        }
    }

    fun list(): List<RecipeStub> = parseList(get("/recipes", "loading recipes"))

    fun recipe(id: String): Recipe = parseRecipe(id, get("/recipes/${DavClient.enc(id)}", "loading a recipe"))

    /** Small photo URL (needs the same sign-in). */
    fun imageUrl(id: String, full: Boolean = false) = "$api/recipes/${DavClient.enc(id)}/image?size=${if (full) "full" else "thumb"}"

    /** The recipe as Cookbook stores it, for editing. */
    fun raw(id: String): Map<String, Any?> = Json.parse(get("/recipes/${DavClient.enc(id)}", "loading a recipe")).obj()

    /** Saves a recipe: a new one ([id] null) or changes to one. Returns its id. */
    fun save(id: String?, recipe: Map<String, Any?>): String {
        val body = if (id != null) recipe + ("id" to id) else recipe
        val r = http.execute(if (id != null) "PUT" else "POST", if (id != null) "$api/recipes/${DavClient.enc(id)}" else "$api/recipes",
            mapOf("Accept" to "application/json"), Json.write(body, ""), "application/json")
        if (r.code == 409) throw DavException("There is already a recipe with that name.", 409)
        if (r.code == 404) throw DavException(if (id != null) "That recipe is no longer in your cookbook." else "The Cookbook app isn't installed in Nextcloud.", 404)
        if (r.code !in 200..299) {
            val msg = runCatching { Json.parse(r.body).obj().str("msg") }.getOrNull()
            throw DavException("Couldn't save the recipe${msg?.let { ": $it" } ?: "."}", r.code)
        }
        val v = runCatching { Json.parse(r.body) }.getOrNull()
        return idString(v) ?: idString(v.obj()["id"]) ?: id ?: r.body.trim()
    }

    fun delete(id: String) {
        val r = http.execute("DELETE", "$api/recipes/${DavClient.enc(id)}", mapOf("Accept" to "application/json"))
        if (r.code != 404 && r.code !in 200..299) throw DavException("Couldn't delete the recipe (${r.code}).", r.code)
    }

    /** Asks Cookbook to import a recipe from a website. Returns the new recipe's id. */
    fun import(url: String): String {
        val r = http.execute("POST", "$api/import", mapOf("Accept" to "application/json"),
            Json.write(mapOf("url" to url.trim()), ""), "application/json")
        if (r.code == 409) throw DavException("That recipe is already in your cookbook.", 409)
        if (r.code == 404) throw DavException("The Cookbook app isn't installed in Nextcloud.", 404)
        if (r.code !in 200..299) {
            val msg = runCatching { Json.parse(r.body).obj().str("msg") }.getOrNull()
            throw DavException("Couldn't import that page${msg?.let { ": $it" } ?: "."}", r.code)
        }
        val o = runCatching { Json.parse(r.body).obj() }.getOrElse { emptyMap() }
        return (o["id"] ?: o["recipe_id"])?.let(::idString) ?: ""
    }

    companion object {
        private fun idString(v: Any?): String? = when (v) {
            is Number -> v.toLong().toString()
            is String -> v
            else -> null
        }

        private fun strings(v: Any?): List<String> = when (v) {
            is String -> v.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            is List<*> -> v.mapNotNull { it as? String }.map { it.trim() }.filter { it.isNotEmpty() }
            else -> emptyList()
        }

        fun parseList(json: String): List<RecipeStub> = Json.parse(json).arr().map { it.obj() }.mapNotNull { o ->
            val id = idString(o["recipe_id"] ?: o["id"]) ?: return@mapNotNull null
            RecipeStub(id, o.str("name") ?: "Recipe", o.str("category")?.ifBlank { null }, strings(o["keywords"]))
        }.sortedBy { it.name.lowercase() }

        fun parseRecipe(id: String, json: String): Recipe {
            val o = Json.parse(json).obj()
            val steps = when (val ins = o["recipeInstructions"]) {
                is String -> ins.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                is List<*> -> ins.flatMap { s ->
                    when (s) {
                        is String -> listOf(s)
                        is Map<*, *> -> {
                            // HowToStep { text } or HowToSection { itemListElement: [...] }
                            val m = s.obj()
                            m.str("text")?.let { listOf(it) } ?: m["itemListElement"].arr().mapNotNull { it.obj().str("text") }
                        }
                        else -> emptyList()
                    }
                }.map { it.trim() }.filter { it.isNotEmpty() }
                else -> emptyList()
            }
            val minutes = o.str("totalTime")?.let(::isoMinutes)?.takeIf { it > 0 }
                ?: run {
                    val p = o.str("prepTime")?.let(::isoMinutes) ?: 0
                    val c = o.str("cookTime")?.let(::isoMinutes) ?: 0
                    (p + c).takeIf { it > 0 }
                }
            val yieldV = o["recipeYield"]
            return Recipe(
                id = idString(o["id"]) ?: id,
                name = o.str("name") ?: "Recipe",
                ingredients = o["recipeIngredient"].arr().mapNotNull { it as? String }.map { it.trim() }.filter { it.isNotEmpty() },
                steps = steps,
                minutes = minutes,
                servings = when (yieldV) { is Number -> yieldV.toInt().toString(); is String -> yieldV.ifBlank { null }; else -> null },
                category = o.str("recipeCategory")?.ifBlank { null },
                keywords = strings(o["keywords"]),
                url = o.str("url")?.ifBlank { null },
            )
        }

        private fun isoMinutes(s: String): Int? = ICal.duration(s.trim())?.toMinutes()?.toInt()

        private fun minutesIso(m: Int?) = if (m != null && m > 0) "PT${m / 60}H${m % 60}M0S" else ""

        /** The editor's view of a recipe as Cookbook stores it. */
        fun draftFrom(o: Map<String, Any?>): RecipeDraft {
            val r = parseRecipe(idString(o["id"]) ?: "", Json.write(o, ""))
            fun mins(k: String) = o.str(k)?.let(::isoMinutes)?.takeIf { it > 0 }
            // Cookbook may hand back its own image path; only a web address is something to show and keep.
            val img = o.str("image")?.takeIf { Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(it) }
            return RecipeDraft(o.str("name") ?: "", o.str("description") ?: "", r.category ?: "", r.keywords.joinToString(", "),
                r.servings ?: "", mins("prepTime"), mins("cookTime"), r.ingredients, r.steps, img ?: "", r.url ?: "")
        }

        /** Puts the editor's fields into a Cookbook recipe, keeping anything else it has (nutrition, tools, dates). */
        fun applyDraft(o: Map<String, Any?>, d: RecipeDraft): Map<String, Any?> {
            val out = LinkedHashMap(o)
            out["name"] = d.name.trim()
            out["description"] = d.description.trim()
            out["recipeCategory"] = d.category.trim()
            out["keywords"] = d.keywords.split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",")
            out["recipeYield"] = d.servings.trim().toIntOrNull()?.takeIf { it > 0 } ?: 1
            out["prepTime"] = minutesIso(d.prepMinutes)
            out["cookTime"] = minutesIso(d.cookMinutes)
            out["totalTime"] = minutesIso((d.prepMinutes ?: 0) + (d.cookMinutes ?: 0))
            out["recipeIngredient"] = d.ingredients.map { it.trim() }.filter { it.isNotEmpty() }
            out["recipeInstructions"] = d.steps.map { it.trim() }.filter { it.isNotEmpty() }
            if (d.image.isNotBlank()) out["image"] = d.image.trim()
            out["url"] = d.url.trim()
            if (out["@context"] == null) out["@context"] = "http://schema.org"
            if (out["@type"] == null) out["@type"] = "Recipe"
            return out
        }
    }
}

/** An ingredient line split into amount and item, e.g. "1 lb chicken thighs, diced" → ("1 lb", "chicken thighs"). */
data class Ingredient(val line: String, val amount: String?, val item: String)

object Ingredients {
    private val UNITS = listOf(
        "cups", "cup", "c", "tablespoons", "tablespoon", "tbsp", "tbs", "tb", "teaspoons", "teaspoon", "tsp",
        "pounds", "pound", "lbs", "lb", "ounces", "ounce", "oz", "grams", "gram", "g", "kilograms", "kg", "kilos",
        "milliliters", "ml", "liters", "liter", "l", "quarts", "quart", "qt", "pints", "pint", "pt", "gallons", "gallon",
        "cans", "can", "jars", "jar", "packages", "package", "pkg", "packets", "packet", "bags", "bag", "boxes", "box",
        "bunches", "bunch", "cloves", "clove", "slices", "slice", "pinch", "pinches", "dash", "sticks", "stick",
        "heads", "head", "sprigs", "sprig", "handfuls", "handful", "pieces", "piece", "dozen",
        "large", "medium", "small",
    ).sortedByDescending { it.length }

    private val NUMBER = "(?:\\d+\\s+\\d+/\\d+|\\d+/\\d+|\\d+(?:[.,]\\d+)?(?:\\s*[-–]\\s*\\d+(?:[.,]\\d+)?)?\\s*[¼½¾⅓⅔⅛]?|[¼½¾⅓⅔⅛])"
    private val LEAD = Regex("^\\s*($NUMBER)\\s*(?:\\(([^)]*)\\)\\s*)?(${UNITS.joinToString("|") { Regex.escape(it) }})?\\.?(?=\\s|$)\\s*(?:of\\s+)?(.*)$", RegexOption.IGNORE_CASE)

    fun parse(line: String): Ingredient {
        val clean = line.trim().replace(Regex("\\s+"), " ")
        val m = LEAD.find(clean)
        var amount: String? = null
        var rest = clean
        if (m != null && m.groupValues[4].isNotBlank()) {
            amount = listOf(m.groupValues[1].trim(), m.groupValues[3].trim()).filter { it.isNotEmpty() }.joinToString(" ")
            rest = m.groupValues[4]
        }
        // Drop preparation notes: "red onion, diced" → "red onion"; "(about 2 cups)" → removed.
        var item = rest.replace(Regex("\\([^)]*\\)"), "").substringBefore(",").substringBefore(" - ").trim()
        item = item.removePrefix("of ").trim().trimEnd('.', ';', ':')
        if (item.isEmpty()) item = clean
        return Ingredient(line, amount, item.replaceFirstChar { it.lowercase() })
    }

    /** True if the shopping list already has something that matches this item. */
    fun onList(item: String, listItems: Collection<String>): Boolean {
        val a = norm(item)
        return listItems.any { b0 -> val b = norm(b0); b.isNotEmpty() && (a == b || a.contains(b) || b.contains(a)) }
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
        .removeSuffix("es").removeSuffix("s")
}
