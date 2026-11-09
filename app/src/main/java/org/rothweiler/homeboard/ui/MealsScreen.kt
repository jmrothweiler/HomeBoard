package org.rothweiler.homeboard.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rothweiler.homeboard.core.CalEvent
import org.rothweiler.homeboard.core.Ingredient
import org.rothweiler.homeboard.core.Ingredients
import org.rothweiler.homeboard.core.Recipe
import org.rothweiler.homeboard.core.RecipeStub
import org.rothweiler.homeboard.core.Store
import org.rothweiler.homeboard.data.Repo
import java.time.LocalDate

private val PHOTO_TINTS = listOf(
    Color(0xFFFFB547) to Color(0xFFE5A26B), Color(0xFFFF7A6B) to Color(0xFFC98BDB), Color(0xFF7BC67E) to Color(0xFF6BB8E5),
    Color(0xFFF2C14E) to Color(0xFFFF7A6B), Color(0xFF6BB8E5) to Color(0xFF7BC67E), Color(0xFFC98BDB) to Color(0xFFFFB547),
)

/** A recipe's photo from Cookbook, with a colorful placeholder while it loads (or if there is none). */
@Composable
fun RecipePhoto(vm: HomeViewModel, id: String?, name: String, height: Dp, full: Boolean = false, modifier: Modifier = Modifier) {
    val url = id?.let { runCatching { vm.recipeImage(it, full) }.getOrNull() }
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, url) {
        value = url?.let { Repo.image(it)?.asImageBitmap() }
    }
    val (a, b) = PHOTO_TINTS[Math.floorMod(name.hashCode(), PHOTO_TINTS.size)]
    Box(
        modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(listOf(a, b))),
        contentAlignment = Alignment.Center,
    ) {
        val image = bmp
        if (image != null) Image(image, name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(name.take(1).uppercase(), color = Color.White, fontSize = (height.value / 3).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MealsToggle(recipesMode: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(14.dp)).background(HB.panel2).padding(4.dp)) {
        listOf(false to "Week plan", true to "Recipes").forEach { (r, label) ->
            val on = r == recipesMode
            Box(
                Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).background(if (on) HB.meal else Color.Transparent)
                    .clickable { if (!on) onChange(r) }.padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = if (on) Color.White else HB.muted, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun MealButton(text: String, modifier: Modifier = Modifier, color: Color = HB.meal, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, modifier.heightIn(min = 52.dp), enabled = enabled, shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)) { Text(text, fontWeight = FontWeight.SemiBold) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MealsScreen(vm: HomeViewModel, wide: Boolean) {
    var recipesMode by rememberSaveable { mutableStateOf(false) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var planDay by remember { mutableStateOf<LocalDate?>(null) }
    var planRecipe by remember { mutableStateOf<RecipeStub?>(null) }
    var dinner by remember { mutableStateOf<CalEvent?>(null) }
    var importing by remember { mutableStateOf(false) }
    var weekList by remember { mutableStateOf(false) }
    var newRecipe by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.loadRecipes() }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val id = openId
        if (id != null) {
            RecipeDetail(vm, id, wide, onBack = { openId = null }, onPlan = { r -> planRecipe = r; planDay = LocalDate.now() })
        } else {
            val ws = vm.mealsWeekStart
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (recipesMode) "Recipes" else "Dinners · ${fmtDate(ws, "MMM d")} – ${fmtDate(ws.plusDays(6), if (ws.month == ws.plusDays(6).month) "d" else "MMM d")}",
                    style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f).align(Alignment.CenterVertically).widthIn(min = 200.dp))
                MealsToggle(recipesMode) { recipesMode = it }
                if (recipesMode) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { importing = true }, shape = RoundedCornerShape(14.dp), modifier = Modifier.heightIn(min = 52.dp)) { Text("+ Add from website", color = HB.meal) }
                    MealButton("+ New recipe") { newRecipe = true }
                }
                else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { vm.showMealsWeek(ws.minusDays(7)) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.heightIn(min = 52.dp)) { Text("‹", color = HB.text, fontSize = 20.sp) }
                    OutlinedButton(onClick = { vm.showMealsWeek(LocalDate.now()) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.heightIn(min = 52.dp)) { Text("This week", color = HB.text) }
                    OutlinedButton(onClick = { vm.showMealsWeek(ws.plusDays(7)) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.heightIn(min = 52.dp)) { Text("›", color = HB.text, fontSize = 20.sp) }
                }
            }
            if (recipesMode) RecipeBrowser(vm, wide, onOpen = { openId = it.id })
            else if (vm.mealsCal() == null) MealsCalendarSetup(vm)
            else {
                if (wide) WeekPlanGrid(vm, ws, onPlan = { planRecipe = null; planDay = it }, onDinner = { dinner = it })
                else WeekPlanList(vm, ws, onPlan = { planRecipe = null; planDay = it }, onDinner = { dinner = it })
                val planned = vm.mealEvents.count { it.recipeId != null }
                if (planned > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MealButton("Add this week's ingredients to Shopping", color = HB.grocery) { weekList = true }
                    Text("$planned dinner${if (planned == 1) "" else "s"} with recipes", color = HB.muted, fontSize = 14.sp)
                }
            }
        }
    }

    planDay?.let { d -> PlanDinnerDialog(vm, d, planRecipe, onClose = { planDay = null; planRecipe = null }) }
    dinner?.let { e ->
        DinnerDialog(vm, e, onOpenRecipe = { rid -> dinner = null; openId = rid }, onClose = { dinner = null })
    }
    if (importing) ImportDialog(vm, onImported = { newId -> openId = newId }) { importing = false }
    if (newRecipe) RecipeEditor(vm, null, onClose = { newRecipe = false }, onSaved = { newId -> recipesMode = true; openId = newId })
    if (weekList) WeekIngredientsDialog(vm) { weekList = false }
}

@Composable
private fun MealsCalendarSetup(vm: HomeViewModel) {
    Section("Set up the dinner plan", tint = HB.meal) {
        Text("Planned dinners are saved as events in a Nextcloud calendar, so they also show up in everyone's phone calendar.",
            color = HB.muted, modifier = Modifier.padding(bottom = 10.dp))
        vm.calendars.filter { it.hasEvents && !it.readOnly }.forEach { c ->
            ListRow(onClick = { vm.chooseMealsCalendar(c) }) {
                Dot(hexColor(c.color)); Text(c.name, fontSize = 18.sp, modifier = Modifier.weight(1f)); Text("Use", color = HB.meal)
            }
            Divider()
        }
        Spacer(Modifier.height(10.dp))
        MealButton("Create a \"Meals\" calendar") { vm.createMealsCalendar() }
        Text("Family members: share the Meals calendar with them in Nextcloud so their devices see the same plan.",
            color = HB.faint, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun DinnerCard(vm: HomeViewModel, e: CalEvent, past: Boolean, photoHeight: Dp, onClick: () -> Unit) {
    val stub = vm.recipes.firstOrNull { it.id == e.recipeId }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(HB.panel).border(1.dp, HB.line, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(8.dp)
    ) {
        Box(Modifier.fillMaxWidth()) {
            RecipePhoto(vm, e.recipeId, e.title, photoHeight)
            if (past) Box(Modifier.matchParentSize().background(HB.panel.copy(alpha = 0.45f)))
        }
        Text(e.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis,
            color = if (past) HB.faint else HB.text, modifier = Modifier.padding(top = 8.dp), lineHeight = 20.sp)
        val minutes = e.recipeId?.let { vm.recipeCache[it]?.minutes }
        if (minutes != null) Text("⏱ $minutes min", color = HB.muted, fontSize = 13.sp)
        else if (stub == null && e.recipeId == null) Text("No recipe", color = HB.faint, fontSize = 13.sp)
    }
}

@Composable
private fun WeekPlanGrid(vm: HomeViewModel, ws: LocalDate, onPlan: (LocalDate) -> Unit, onDinner: (CalEvent) -> Unit) {
    val today = LocalDate.now()
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        (0L..6L).map { ws.plusDays(it) }.forEach { d ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(fmtDate(d, "EEE").uppercase(), color = HB.muted, fontSize = 13.sp, letterSpacing = 1.sp)
                Box(Modifier.size(36.dp).clip(CircleShape).background(if (d == today) HB.accent else Color.Transparent), contentAlignment = Alignment.Center) {
                    Text(d.dayOfMonth.toString(), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (d == today) Color.White else HB.text)
                }
                val dinners = vm.dinnersOn(d)
                dinners.forEach { e -> DinnerCard(vm, e, past = d < today, photoHeight = 120.dp) { onDinner(e) } }
                Box(
                    Modifier.fillMaxWidth().heightIn(min = if (dinners.isEmpty()) 220.dp else 52.dp).clip(RoundedCornerShape(14.dp))
                        .border(1.5.dp, HB.line, RoundedCornerShape(14.dp)).clickable { onPlan(d) },
                    contentAlignment = Alignment.Center,
                ) { Text(if (dinners.isEmpty()) "+ Plan dinner" else "+", color = HB.faint, fontSize = 15.sp) }
            }
        }
    }
}

@Composable
private fun WeekPlanList(vm: HomeViewModel, ws: LocalDate, onPlan: (LocalDate) -> Unit, onDinner: (CalEvent) -> Unit) {
    val today = LocalDate.now()
    Section("This week's dinners", tint = HB.meal) {
        (0L..6L).map { ws.plusDays(it) }.forEachIndexed { i, d ->
            if (i > 0) Divider()
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text(fmtDate(d, "EEEE, MMM d").uppercase(), color = if (d == today) HB.accent else HB.text, fontWeight = FontWeight.Bold,
                    fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { onPlan(d) }) { Text("+", color = HB.meal, fontSize = 22.sp) }
            }
            val dinners = vm.dinnersOn(d)
            if (dinners.isEmpty()) Text("Nothing planned", color = HB.faint, fontSize = 15.sp, modifier = Modifier.padding(bottom = 8.dp))
            dinners.forEach { e ->
                Row(Modifier.fillMaxWidth().clickable { onDinner(e) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.width(64.dp)) { RecipePhoto(vm, e.recipeId, e.title, 48.dp) }
                    Text(e.title, fontSize = 17.sp, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun DinnerDialog(vm: HomeViewModel, e: CalEvent, onOpenRecipe: (String) -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(e.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RecipePhoto(vm, e.recipeId, e.title, 160.dp)
                Text("Dinner · ${fmtDate(e.start.toLocalDate())}", color = HB.muted)
            }
        },
        confirmButton = {
            Row {
                val rid = e.recipeId
                if (rid != null) TextButton(onClick = { onOpenRecipe(rid) }) { Text("Open recipe", color = HB.meal) }
                TextButton(onClick = onClose) { Text("Close") }
            }
        },
        dismissButton = { ConfirmButton("Remove from plan") { vm.removeDinner(e); onClose() } },
    )
}

@Composable
private fun PlanDinnerDialog(vm: HomeViewModel, initialDay: LocalDate, preset: RecipeStub?, onClose: () -> Unit) {
    var day by remember { mutableStateOf(initialDay) }
    var query by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(preset) }
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Plan dinner") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField("Day", day) { if (it != null) day = it }
                if (preset == null) {
                    OutlinedTextField(query, { query = it }, label = { Text("Search recipes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    val shown = vm.recipes.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }.take(30)
                    if (vm.cookbookProblem != null && vm.recipes.isEmpty()) Text(vm.cookbookProblem ?: "", color = HB.warn, fontSize = 14.sp)
                    shown.forEach { r ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(if (picked?.id == r.id) HB.meal.copy(alpha = 0.18f) else Color.Transparent)
                                .clickable { picked = r; text = "" }.padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(Modifier.width(56.dp)) { RecipePhoto(vm, r.id, r.name, 40.dp) }
                            Text(r.name, fontSize = 16.sp, modifier = Modifier.weight(1f))
                            if (picked?.id == r.id) Text("✓", color = HB.meal, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        }
                    }
                    OutlinedTextField(text, { text = it; if (it.isNotBlank()) picked = null }, label = { Text("…or type a dinner (e.g. Leftovers, Eat out)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.width(72.dp)) { RecipePhoto(vm, preset.id, preset.name, 52.dp) }
                        Text(preset.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = picked != null || text.isNotBlank(), onClick = { vm.planDinner(day, picked, text); onClose() }) { Text("Save", color = HB.meal) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecipeBrowser(vm: HomeViewModel, wide: Boolean, onOpen: (RecipeStub) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    if (!vm.recipesLoaded) { CircularProgressIndicator(color = HB.meal); return }
    vm.cookbookProblem?.let { p ->
        Section("Cookbook", tint = HB.meal) {
            Text(p, fontSize = 17.sp)
            Text("Cookbook is a free Nextcloud app. Once it's on, add recipes here with \"Add from website\" or in Nextcloud.",
                color = HB.muted, modifier = Modifier.padding(top = 6.dp))
            TextButton(onClick = { vm.loadRecipes(force = true) }) { Text("Try again", color = HB.meal) }
        }
        return
    }
    val tags = (vm.recipes.mapNotNull { it.category } + vm.recipes.flatMap { it.keywords })
        .groupingBy { it.trim() }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.filter { it.isNotEmpty() }.take(8)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(query, { query = it }, placeholder = { Text("Search recipes…") }, singleLine = true, modifier = Modifier.widthIn(min = 240.dp).weight(1f))
        tags.forEachIndexed { i, t -> ChipButton(t, on = tag == t, color = HB.rainbow[i % 5]) { tag = if (tag == t) null else t } }
    }
    val shown = vm.recipes.filter { r ->
        (query.isBlank() || r.name.contains(query.trim(), ignoreCase = true)) &&
            (tag == null || r.category == tag || tag in r.keywords)
    }
    if (shown.isEmpty()) {
        Empty(if (vm.recipes.isEmpty()) "No recipes yet. Tap \"Add from website\" and paste a recipe page's address." else "No recipes match.")
        return
    }
    val perRow = if (wide) 4 else 2
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        shown.chunked(perRow).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                row.forEach { r ->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(HB.panel).border(1.dp, HB.line, RoundedCornerShape(14.dp))
                            .clickable { onOpen(r) }.padding(8.dp)
                    ) {
                        RecipePhoto(vm, r.id, r.name, if (wide) 120.dp else 100.dp)
                        Text(r.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp, start = 2.dp))
                        r.category?.let { Text(it, color = HB.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 2.dp)) }
                    }
                }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ImportDialog(vm: HomeViewModel, onImported: (String) -> Unit, onClose: () -> Unit) {
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Add a recipe from a website") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Paste the address of a recipe page. Cookbook reads the ingredients, steps and photo from it.", color = HB.muted)
                OutlinedTextField(url, { url = it }, label = { Text("https://…") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = url.startsWith("http"), onClick = { vm.importRecipe(url, onImported); onClose() }) { Text("Add", color = HB.meal) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

/** Ingredient list with checkboxes and a store picker; adds the ticked ones to Shopping. */
@Composable
private fun IngredientPicker(vm: HomeViewModel, items: List<Ingredient>, onAdded: () -> Unit = {}) {
    val checked = remember(items) { androidx.compose.runtime.mutableStateMapOf<Int, Boolean>().apply {
        items.forEachIndexed { i, ing -> put(i, !vm.ingredientOnList(ing)) }
    } }
    var store by remember { mutableStateOf<Store?>(null) }
    items.forEachIndexed { i, ing ->
        val onList = vm.ingredientOnList(ing)
        if (i > 0) Divider()
        Row(Modifier.fillMaxWidth().clickable { checked[i] = !(checked[i] ?: false) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked[i] ?: false, { checked[i] = it }, colors = CheckboxDefaults.colors(checkedColor = HB.grocery))
            Text(ing.amount ?: "", color = HB.muted, modifier = Modifier.width(90.dp), fontSize = 15.sp)
            Text(ing.item, fontSize = 17.sp, modifier = Modifier.weight(1f), color = if (checked[i] == true) HB.text else HB.faint)
            if (onList) Text("ON LIST", color = HB.grocery, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(HB.grocery.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 3.dp))
        }
    }
    val n = checked.values.count { it }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
        if (vm.house.stores.isNotEmpty()) Picker(null, listOf<Store?>(null) + vm.house.stores, store, { it?.name ?: "Any store" },
            Modifier.widthIn(min = 150.dp, max = 220.dp), leading = { s -> if (s != null) StoreIcon(vm, s, 22) }) { store = it }
        MealButton(if (n == 0) "Nothing selected" else "Add $n to Shopping", Modifier.weight(1f), color = HB.grocery, enabled = n > 0) {
            vm.addIngredients(items.filterIndexed { i, _ -> checked[i] == true }, store, onAdded)
        }
    }
}

@Composable
private fun RecipeDetail(vm: HomeViewModel, id: String, wide: Boolean, onBack: () -> Unit, onPlan: (RecipeStub) -> Unit) {
    // recipeVersion changes when a recipe is saved, so an edited recipe reloads.
    var recipe by remember(id, vm.recipeVersion) { mutableStateOf<Recipe?>(vm.recipeCache[id]) }
    var problem by remember(id) { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(id, vm.recipeVersion) {
        if (recipe == null) try { recipe = vm.recipe(id) } catch (e: Exception) { problem = e.message }
    }
    val actions: @Composable () -> Unit = {
        recipe?.let { r ->
            ConfirmButton("Delete") { vm.deleteRecipe(id) { onBack() } }
            OutlinedButton(onClick = { editing = true }, shape = RoundedCornerShape(14.dp), modifier = Modifier.heightIn(min = 52.dp)) { Text("Edit", color = HB.text) }
            MealButton("Plan this dinner") { onPlan(RecipeStub(r.id, r.name, r.category, r.keywords)) }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onBack, shape = RoundedCornerShape(14.dp), modifier = Modifier.heightIn(min = 52.dp)) { Text("‹ Recipes", color = HB.text) }
        Text(recipe?.name ?: vm.recipes.firstOrNull { it.id == id }?.name ?: "Recipe", style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        recipe?.minutes?.let { Text("⏱ $it min", color = HB.muted) }
        if (wide) actions()
    }
    // On a phone the buttons go on their own row.
    if (!wide) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { actions() }
    if (editing) RecipeEditor(vm, id, onClose = { editing = false })
    problem?.let { Text(it, color = HB.bad) }
    val r = recipe ?: run { if (problem == null) CircularProgressIndicator(color = HB.meal); return }
    val parsed = remember(r) { r.ingredients.map { Ingredients.parse(it) } }
    val ingredients: @Composable () -> Unit = {
        Section("Ingredients", tint = HB.grocery, action = { r.servings?.let { Text("Serves $it", color = HB.muted) } }) {
            if (parsed.isEmpty()) Empty("This recipe has no ingredient list.") else IngredientPicker(vm, parsed)
        }
    }
    val steps: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            RecipePhoto(vm, r.id, r.name, 220.dp, full = true)
            Section("Steps", tint = HB.meal) {
                if (r.steps.isEmpty()) Empty("No steps written down.")
                r.steps.forEachIndexed { i, s ->
                    if (i > 0) Divider()
                    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(28.dp).clip(CircleShape).background(HB.meal), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                        Text(s, fontSize = 16.sp, lineHeight = 23.sp, modifier = Modifier.weight(1f))
                    }
                }
                r.url?.let { Text("From $it", color = HB.faint, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
            }
        }
    }
    if (wide) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.weight(1f)) { ingredients() }
        Box(Modifier.weight(1f)) { steps() }
    } else { ingredients(); steps() }
}

@Composable
private fun WeekIngredientsDialog(vm: HomeViewModel, onClose: () -> Unit) {
    var items by remember { mutableStateOf<List<Ingredient>?>(null) }
    LaunchedEffect(Unit) { items = runCatching { vm.weekIngredientsNeeded() }.getOrElse { emptyList() } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("This week's ingredients") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val l = items
                when {
                    l == null -> CircularProgressIndicator(color = HB.meal)
                    l.isEmpty() -> Text("Everything for this week's dinners is already on the shopping list.")
                    else -> {
                        Text("Not on the shopping list yet. Untick anything you already have.", color = HB.muted, modifier = Modifier.padding(bottom = 6.dp))
                        IngredientPicker(vm, l, onAdded = onClose)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}
