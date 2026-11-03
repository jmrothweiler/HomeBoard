package org.rothweiler.homeboard.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rothweiler.homeboard.core.Member
import org.rothweiler.homeboard.core.TaskItem
import java.time.LocalDate
import java.time.ZoneId

/* ---------------------------------------------------------------- shared */

@Composable
fun ScreenTitle(text: String, actions: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(text, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        actions()
    }
}

/** Asks which Nextcloud task list to use, or creates one. */
@Composable
fun ListSetup(vm: HomeViewModel, kind: ListKind) {
    val lists = vm.calendars.filter { it.hasTasks }
    var name by remember { mutableStateOf(if (kind == ListKind.TODO) "HomeBoard To-Do" else "Shopping") }
    Section(if (kind == ListKind.TODO) "Choose a to-do list" else "Choose a shopping list", tint = if (kind == ListKind.TODO) HB.todo else HB.grocery) {
        Text(
            "HomeBoard keeps this list in Nextcloud Tasks, so it also shows up in the Tasks app. " +
                "Everyone in the house should pick the same list — share it from Nextcloud first if it belongs to someone else.",
            color = HB.muted, modifier = Modifier.padding(bottom = 10.dp),
        )
        val otherKind = if (kind == ListKind.TODO) ListKind.GROCERY else ListKind.TODO
        val usedByOther = vm.listCal(otherKind)?.href
        lists.forEach { c ->
            val taken = c.href == usedByOther
            ListRow(onClick = if (taken) null else ({ vm.chooseList(kind, c) })) {
                Dot(hexColor(c.color))
                Text(c.name, fontSize = 18.sp, modifier = Modifier.weight(1f), color = if (taken) HB.faint else HB.text)
                if (c.readOnly) Text("read only", color = HB.faint)
                if (taken) Text("used for ${if (otherKind == ListKind.TODO) "To-Do" else "Shopping"}", color = HB.faint)
                else Text("Use", color = HB.accent)
            }
            Divider()
        }
        if (vm.calendars.isEmpty()) Empty("Loading your lists…")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("New list name") }, singleLine = true, modifier = Modifier.weight(1f))
            PrimaryButton("Create", enabled = name.isNotBlank()) { vm.createList(kind, name) }
        }
    }
}

/* ---------------------------------------------------------------- to-do */

@Composable
fun TodoRow(vm: HomeViewModel, t: TaskItem, onEdit: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val due = t.due(zone)
    val today = LocalDate.now()
    ListRow(onClick = onEdit) {
        BigCheck(t.done, HB.todo) { vm.toggle(ListKind.TODO, t) }
        Column(Modifier.weight(1f)) {
            Text(t.summary, fontSize = 19.sp, color = if (t.done) HB.faint else HB.text,
                textDecoration = if (t.done) TextDecoration.LineThrough else null)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                MemberTag(vm.memberOf(t))
                if (due != null && !t.done) {
                    val (label, color) = when {
                        due < today -> "Overdue · ${fmtDate(due, "MMM d")}" to HB.bad
                        due == today -> "Due today" to HB.warn
                        due == today.plusDays(1) -> "Due tomorrow" to HB.muted
                        else -> "Due ${fmtDate(due, "EEE, MMM d")}" to HB.muted
                    }
                    Text(label, color = color, fontSize = 15.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodoScreen(vm: HomeViewModel) {
    var filter by remember { mutableStateOf<String?>(null) }   // member id, null = everyone
    var editing by remember { mutableStateOf<TaskItem?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val done = vm.todos.count { it.done }
        ScreenTitle("To-Do") {
            if (done > 0) TextButton(onClick = { vm.clearDone(ListKind.TODO) }) { Text("Clear finished ($done)", color = HB.accent) }
        }
        SharedListWarning(vm, ListKind.TODO)
        if (vm.listCal(ListKind.TODO) == null) ListSetup(vm, ListKind.TODO) else TodoBody(vm, filter, { filter = it }, onEdit = { editing = it })
    }
    editing?.let { t -> EditTodoDialog(vm, t) { editing = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodoBody(vm: HomeViewModel, filter: String?, setFilter: (String?) -> Unit, onEdit: (TaskItem) -> Unit) {
    var text by remember { mutableStateOf("") }
    var who by remember { mutableStateOf<Member?>(null) }
    var due by remember { mutableStateOf<LocalDate?>(null) }
    val members = vm.house.members
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {

        if (members.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ChipButton("Everyone", on = filter == null, color = HB.todo) { setFilter(null) }
            members.forEach { m -> ChipButton(m.name, on = filter == m.id, color = hexColor(m.color), leading = { if (filter != m.id) Dot(hexColor(m.color)) }) { setFilter(m.id); who = m } }
        }

        val add = {
            if (text.isNotBlank()) { vm.addTodo(text, who, due); text = ""; due = null }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(text, { text = it }, placeholder = { Text("Add a task…") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                modifier = Modifier.widthIn(min = 240.dp).weight(1f))
            if (members.isNotEmpty()) Picker(null, listOf<Member?>(null) + members, who, { it?.name ?: "Anyone" },
                Modifier.widthIn(min = 150.dp, max = 220.dp), leading = { m -> if (m != null) Dot(hexColor(m.color)) }) { who = it }
            DateField(null, due, Modifier.widthIn(min = 150.dp, max = 220.dp), placeholder = "Due date") { due = it }
            PrimaryButton("Add", enabled = text.isNotBlank()) { add() }
        }

        val shown = vm.todos.filter { filter == null || vm.memberOf(it)?.id == filter }
            .sortedWith(compareBy<TaskItem>({ it.done }, { it.due(ZoneId.systemDefault()) ?: LocalDate.MAX }, { it.summary.lowercase() }))
        Section("Tasks", tint = HB.todo) {
            if (shown.isEmpty()) Empty("Nothing to do. Add a task above.")
            shown.forEachIndexed { i, t -> if (i > 0) Divider(); TodoRow(vm, t) { onEdit(t) } }
        }
    }
}

@Composable
private fun EditTodoDialog(vm: HomeViewModel, t: TaskItem, onClose: () -> Unit) {
    var text by remember { mutableStateOf(t.summary) }
    var who by remember { mutableStateOf(vm.memberOf(t)) }
    var due by remember { mutableStateOf(t.due(ZoneId.systemDefault())) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Edit task") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(text, { text = it }, label = { Text("Task") }, modifier = Modifier.fillMaxWidth())
                if (vm.house.members.isNotEmpty()) Picker("Who", listOf<Member?>(null) + vm.house.members, who, { it?.name ?: "Anyone" },
                    leading = { m -> if (m != null) Dot(hexColor(m.color)) }) { who = it }
                DateField("Due date (optional)", due) { due = it }
            }
        },
        confirmButton = { TextButton(onClick = { vm.editTodo(t, text.ifBlank { t.summary }, who, due); onClose() }) { Text("Save") } },
        dismissButton = {
            Row {
                ConfirmButton("Delete") { vm.deleteTask(ListKind.TODO, t); onClose() }
                TextButton(onClick = onClose) { Text("Cancel") }
            }
        },
    )
}

/* ---------------------------------------------------------------- shopping (stored as the "grocery" list) */

private typealias StoreT = org.rothweiler.homeboard.core.Store

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroceryScreen(vm: HomeViewModel) {
    var editing by remember { mutableStateOf<TaskItem?>(null) }
    var storeId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }   // null = all stores
    var editingStore by remember { mutableStateOf<StoreT?>(null) }
    var addingStore by remember { mutableStateOf(false) }
    val store = vm.house.stores.firstOrNull { it.id == storeId }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val done = vm.groceries.filter { it.done && (store == null || vm.storeOf(it)?.id == store.id) }
        ScreenTitle("Shopping") {
            val allDone = vm.groceries.count { it.done }
            if (allDone > 0) TextButton(onClick = { vm.clearDone(ListKind.GROCERY) }) { Text("Clear checked ($allDone)", color = HB.grocery) }
        }
        SharedListWarning(vm, ListKind.GROCERY)
        if (vm.listCal(ListKind.GROCERY) == null) ListSetup(vm, ListKind.GROCERY)
        else {
            StoreTabs(vm, store, onSelect = { st -> if (st != null && st.id == storeId) editingStore = st else storeId = st?.id },
                onAdd = { addingStore = true })
            ShoppingBody(vm, store, done, onEdit = { editing = it })
        }
    }
    editing?.let { g -> EditGroceryDialog(vm, g) { editing = null } }
    if (addingStore) StoreDialog(vm, null, onSaved = { storeId = it.id }) { addingStore = false }
    editingStore?.let { st -> StoreDialog(vm, st, onSaved = {}, onDeleted = { storeId = null }) { editingStore = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StoreTabs(vm: HomeViewModel, selected: StoreT?, onSelect: (StoreT?) -> Unit, onAdd: () -> Unit) {
    val open = vm.groceries.filter { !it.done }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ChipButton("All stores · ${open.size}", on = selected == null, color = HB.grocery) { onSelect(null) }
            vm.house.stores.forEach { st ->
                val c = hexColor(st.color)
                val n = open.count { vm.storeOf(it)?.id == st.id }
                ChipButton("${st.name} · $n", on = selected?.id == st.id, color = c,
                    leading = { StoreIcon(vm, st, 26, if (selected?.id == st.id) androidx.compose.ui.graphics.Color.White else c) }) { onSelect(st) }
            }
            ChipButton("+ Store") { onAdd() }
        }
        if (selected != null) Text("Tap ${selected.name} again to rename or remove it.", color = HB.faint, fontSize = 13.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShoppingBody(vm: HomeViewModel, store: StoreT?, done: List<TaskItem>, onEdit: (TaskItem) -> Unit) {
    var text by remember { mutableStateOf("") }
    var aisle by remember { mutableStateOf<String?>(null) }
    var addTo by remember(store?.id) { mutableStateOf(store) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val add = { if (text.isNotBlank()) { vm.addGrocery(text, aisle, store ?: addTo); text = "" } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(text, { text = it }, placeholder = { Text(if (store != null) "Add an item for ${store.name}…" else "Add an item…") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                modifier = Modifier.widthIn(min = 240.dp).weight(1f))
            Picker(null, listOf<String?>(null) + AISLES, aisle, { it ?: "Aisle…" }, Modifier.widthIn(min = 150.dp, max = 220.dp)) { aisle = it }
            if (store == null && vm.house.stores.isNotEmpty()) Picker(null, listOf<StoreT?>(null) + vm.house.stores, addTo, { it?.name ?: "Any store" },
                Modifier.widthIn(min = 150.dp, max = 220.dp), leading = { st -> if (st != null) StoreIcon(vm, st, 22) }) { addTo = it }
            Button(onClick = { add() }, enabled = text.isNotBlank(), modifier = Modifier.heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = HB.grocery, contentColor = androidx.compose.ui.graphics.Color.White)) {
                Text("Add", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            }
        }

        val onList = vm.groceries.filter { !it.done }.map { it.summary.lowercase() }.toSet()
        val suggestions = vm.house.groceryHistory.entries
            .filter { it.key !in onList && (store == null || it.value.store.equals(store.name, ignoreCase = true)) }
            .sortedWith(compareByDescending<Map.Entry<String, org.rothweiler.homeboard.core.GroceryUse>> { it.value.count }.thenByDescending { it.value.last })
            .take(16)
        if (suggestions.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (store != null) "Add again at ${store.name}" else "Add again", color = HB.muted, fontSize = 15.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                suggestions.forEachIndexed { i, (_, g) ->
                    ChipButton("+ ${g.text}", color = vm.storeColor(store?.name ?: g.store)) {
                        vm.addGrocery(g.text, g.aisle, store ?: g.store?.let { vm.house.storeByName(it) })
                    }
                }
            }
        }

        val open = vm.groceries.filter { !it.done && (store == null || vm.storeOf(it)?.id == store.id) }
        val tint = store?.let { hexColor(it.color) } ?: HB.grocery
        Section(store?.name ?: "All stores", tint = tint) {
            if (open.isEmpty() && done.isEmpty()) Empty(if (store != null) "Nothing to buy at ${store.name}." else "The list is empty.")
            if (store == null && vm.house.stores.isNotEmpty()) {
                // Everything, grouped by store.
                val groups = open.groupBy { vm.storeOf(it)?.id }
                (vm.house.stores.map { it.id } + listOf<String?>(null)).filter { it in groups }.forEach { id ->
                    val st = vm.house.stores.firstOrNull { it.id == id }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                        if (st != null) StoreIcon(vm, st, 22) else Dot(HB.faint, 10)
                        Text((st?.name ?: "Any store").uppercase(), color = st?.let { hexColor(it.color) } ?: HB.muted,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 13.sp)
                    }
                    groups.getValue(id).sortedWith(compareBy({ AISLES.indexOf(vm.aisleOf(it)).let { i -> if (i < 0) 99 else i } }, { it.summary.lowercase() }))
                        .forEachIndexed { i, g -> if (i > 0) Divider(); GroceryRow(vm, g, showStore = false) { onEdit(g) } }
                }
            } else {
                // One store (or no stores yet): grouped by aisle.
                val groups = open.groupBy { vm.aisleOf(it) ?: "Other" }
                val order = AISLES.filter { it in groups } + groups.keys.filter { it !in AISLES && it != "Other" }.sorted() + listOf("Other").filter { it in groups }
                order.forEach { a ->
                    if (order.size > 1 || a != "Other") Text(a.uppercase(), color = HB.grocery, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
                    groups.getValue(a).sortedBy { it.summary.lowercase() }.forEachIndexed { i, g -> if (i > 0) Divider(); GroceryRow(vm, g, showStore = false) { onEdit(g) } }
                }
            }
            if (done.isNotEmpty()) {
                Text("IN THE CART", color = HB.grocery, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
                done.forEachIndexed { i, g -> if (i > 0) Divider(); GroceryRow(vm, g, showStore = store == null) { onEdit(g) } }
            }
        }
    }
}

@Composable
private fun GroceryRow(vm: HomeViewModel, g: TaskItem, showStore: Boolean, onEdit: () -> Unit) {
    ListRow(onClick = onEdit) {
        val c = vm.itemColor(g)
        // Every item wears its store's color: the check box and a stripe on the left.
        Box(Modifier.width(5.dp).height(40.dp).clip(RoundedCornerShape(3.dp)).background(if (g.done) c.copy(alpha = 0.35f) else c))
        BigCheck(g.done, c, ringTint = true) { vm.toggle(ListKind.GROCERY, g) }
        Text(g.summary, fontSize = 19.sp, color = if (g.done) HB.faint else HB.text,
            textDecoration = if (g.done) TextDecoration.LineThrough else null, modifier = Modifier.weight(1f))
        g.description?.let { Text("× $it", color = HB.muted) }
        if (showStore) vm.storeOf(g)?.let { st ->
            val sc = hexColor(st.color)
            StoreIcon(vm, st, 22)
            Text(st.name, color = sc, fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(sc.copy(alpha = 0.13f)).padding(horizontal = 10.dp, vertical = 4.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditGroceryDialog(vm: HomeViewModel, g: TaskItem, onClose: () -> Unit) {
    var text by remember { mutableStateOf(g.summary) }
    var qty by remember { mutableStateOf(g.description ?: "") }
    var aisle by remember { mutableStateOf(vm.aisleOf(g)) }
    var store by remember { mutableStateOf(vm.storeOf(g)) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Edit item") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(text, { text = it }, label = { Text("Item") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(qty, { qty = it }, label = { Text("How many (e.g. 2, 1 lb)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (vm.house.stores.isNotEmpty()) {
                    FieldLabel("Store")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChipButton("Any store", on = store == null, color = HB.grocery) { store = null }
                        vm.house.stores.forEach { st -> ChipButton(st.name, on = store?.id == st.id, color = hexColor(st.color), leading = { StoreIcon(vm, st, 22) }) { store = st } }
                    }
                }
                FieldLabel("Aisle")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (listOf<String?>(null) + AISLES).forEach { a -> ChipButton(a ?: "None", on = aisle == a) { aisle = a } }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.editGrocery(g, text.ifBlank { g.summary }, qty, aisle, store); onClose() }) { Text("Save") } },
        dismissButton = {
            Row {
                ConfirmButton("Remove") { vm.deleteTask(ListKind.GROCERY, g); onClose() }
                TextButton(onClick = onClose) { Text("Cancel") }
            }
        },
    )
}

private val STORE_COLORS = listOf("#2d9cdb", "#f0444f", "#ff7a3d", "#8b5cf6", "#22b573", "#ec4899", "#ffc24b", "#14b8a6", "#64748b")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StoreDialog(vm: HomeViewModel, st: StoreT?, onSaved: (StoreT) -> Unit, onDeleted: () -> Unit = {}, onClose: () -> Unit) {
    var name by remember { mutableStateOf(st?.name ?: "") }
    var color by remember { mutableStateOf(st?.color ?: STORE_COLORS[vm.house.stores.size % STORE_COLORS.size]) }
    var website by remember { mutableStateOf(st?.website ?: "") }
    var icon by remember { mutableStateOf(st?.icon) }
    var fetching by remember { mutableStateOf(false) }
    val id = remember { st?.id ?: org.rothweiler.homeboard.core.House.newId() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (st == null) "Add a store" else "Edit store") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Store name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
                FieldLabel("Color")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.widthIn(max = 420.dp)) {
                    STORE_COLORS.forEach { c ->
                        Box(Modifier.size(46.dp).clip(CircleShape).background(hexColor(c))
                            .border(3.dp, if (c == color) HB.text else androidx.compose.ui.graphics.Color.Transparent, CircleShape)
                            .clickable { color = c })
                    }
                    CustomColorSwatch(color, STORE_COLORS, 46.dp) { color = it }
                }
                // Offer the icon's own main color once there is an icon.
                val iconColor by androidx.compose.runtime.produceState<String?>(null, icon) {
                    value = if (icon == null) null else vm.iconColor(StoreT(id, name, color, website, icon))
                }
                iconColor?.let { ic ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(32.dp).clip(CircleShape).background(hexColor(ic))
                            .border(3.dp, if (ic.equals(color, ignoreCase = true)) HB.text else androidx.compose.ui.graphics.Color.Transparent, CircleShape))
                        TextButton(onClick = { color = ic }) { Text(if (ic.equals(color, ignoreCase = true)) "Using the icon's color" else "Use the icon's color", color = hexColor(ic)) }
                    }
                }
                FieldLabel("Icon (optional)")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StoreIcon(vm, StoreT(id, name.ifBlank { "?" }, color, website, icon), 52)
                    OutlinedTextField(website, { website = it }, label = { Text("Store website, e.g. aldi.us") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri), modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlainButton(if (fetching) "Getting icon…" else "Get icon from website") {
                        if (!fetching && website.isNotBlank()) {
                            fetching = true
                            vm.fetchStoreIcon(StoreT(id, name, color, website, icon), website) { got -> icon = got.icon; fetching = false }
                        }
                    }
                    if (icon != null) TextButton(onClick = { icon = null }) { Text("Remove icon", color = HB.muted) }
                }
                if (st != null) Text("Removing a store keeps its items on the list as \"Any store\".", color = HB.faint, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                val saved = StoreT(id, name.trim(), color, website.trim().ifEmpty { null }, icon)
                vm.saveStore(saved); onSaved(saved); onClose()
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (st != null) ConfirmButton("Remove") { vm.deleteStore(st); onDeleted(); onClose() }
                TextButton(onClick = onClose) { Text("Cancel") }
            }
        },
    )
}

/** Shown on To-Do and Shopping when both use the same Nextcloud list. */
@Composable
fun SharedListWarning(vm: HomeViewModel, kind: ListKind) {
    if (!vm.listsShared()) return
    val name = vm.listCal(kind)?.name ?: "the same list"
    Section("Same list as ${if (kind == ListKind.TODO) "Shopping" else "To-Do"}", tint = HB.bad) {
        Text("To-Do and Shopping are both using the Nextcloud list \"$name\", so they show the same items. " +
            "Give ${if (kind == ListKind.TODO) "To-Do" else "Shopping"} its own list:", fontSize = 16.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
            PrimaryButton("Create a new ${if (kind == ListKind.TODO) "To-Do" else "Shopping"} list") {
                vm.clearList(kind); vm.createList(kind, if (kind == ListKind.TODO) "HomeBoard To-Do" else "Shopping")
            }
            PlainButton("Choose another list") { vm.clearList(kind) }
        }
        Text("Nothing is deleted. Items already on \"$name\" stay there.", color = HB.faint, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

/**
 * A store's icon (fetched from its website) in a small white circle with a ring in the store's color,
 * or just a colored dot when it has no icon.
 */
@Composable
fun StoreIcon(vm: HomeViewModel, st: StoreT, size: Int, dotColor: androidx.compose.ui.graphics.Color? = null) {
    val url = vm.storeIconUrl(st)
    val bmp by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, url) {
        value = url?.let { org.rothweiler.homeboard.data.Repo.image(it)?.asImageBitmap() }
    }
    val image = bmp
    if (image == null) {
        Dot(dotColor ?: hexColor(st.color), maxOf(10, size / 2))
    } else {
        Box(Modifier.size(size.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color.White)
            .border(1.5.dp, hexColor(st.color), CircleShape).padding((size / 8).dp), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Image(image, st.name, Modifier.fillMaxWidth())
        }
    }
}
