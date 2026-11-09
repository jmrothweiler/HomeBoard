package org.rothweiler.homeboard.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rothweiler.homeboard.core.RecipeDraft

/** Add a recipe ([id] null) or change one; saved in Nextcloud Cookbook. [onSaved] gets the recipe's id. Matches the web app. */
@Composable
fun RecipeEditor(vm: HomeViewModel, id: String?, onClose: () -> Unit, onSaved: (String) -> Unit = {}) {
    var raw by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var loaded by remember { mutableStateOf(id == null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var keywords by remember { mutableStateOf("") }
    var servings by remember { mutableStateOf("") }
    var prep by remember { mutableStateOf("") }
    var cook by remember { mutableStateOf("") }
    var ingredients by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf("") }
    var image by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    LaunchedEffect(id) {
        if (id == null) return@LaunchedEffect
        try {
            val (r, d) = vm.recipeForEditing(id)
            raw = r
            name = d.name; description = d.description; category = d.category; keywords = d.keywords; servings = d.servings
            prep = d.prepMinutes?.toString() ?: ""; cook = d.cookMinutes?.toString() ?: ""
            ingredients = d.ingredients.joinToString("\n"); steps = d.steps.joinToString("\n"); image = d.image; url = d.url
            loaded = true
        } catch (e: Exception) { problem = e.message }
    }
    fun lines(s: String) = s.lines().map { it.trim() }.filter { it.isNotEmpty() }
    fun digits(v: String) = v.filter { it.isDigit() }.take(4)
    val number = KeyboardOptions(keyboardType = KeyboardType.Number)

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (id == null) "New recipe" else "Edit recipe") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    problem != null -> Text(problem!!, color = HB.bad)
                    !loaded -> CircularProgressIndicator(color = HB.meal)
                    else -> {
                        OutlinedTextField(name, { name = it }, label = { Text("Recipe name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(description, { description = it }, label = { Text("Short description (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(category, { category = it }, label = { Text("Category") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(keywords, { keywords = it }, label = { Text("Keywords") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(servings, { servings = digits(it) }, label = { Text("Serves") }, singleLine = true, keyboardOptions = number, modifier = Modifier.weight(1f))
                            OutlinedTextField(prep, { prep = digits(it) }, label = { Text("Prep (min)") }, singleLine = true, keyboardOptions = number, modifier = Modifier.weight(1f))
                            OutlinedTextField(cook, { cook = digits(it) }, label = { Text("Cook (min)") }, singleLine = true, keyboardOptions = number, modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(ingredients, { ingredients = it }, label = { Text("Ingredients — one per line") }, minLines = 5, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(steps, { steps = it }, label = { Text("Steps — one per line") }, minLines = 4, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(image, { image = it }, label = { Text("Picture link (optional)") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(url, { url = it }, label = { Text("Recipe website (optional)") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
                        Text("Saved in Nextcloud Cookbook.", color = HB.faint, fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = loaded && name.isNotBlank(), onClick = {
                vm.saveRecipe(id, raw, RecipeDraft(name, description, category, keywords, servings, prep.toIntOrNull()?.takeIf { it > 0 },
                    cook.toIntOrNull()?.takeIf { it > 0 }, lines(ingredients), lines(steps), image, url)) { saved -> onSaved(saved); onClose() }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
