package io.github.sub2sabz.mobgit.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

data class Field(val label: String, val initial: String = "", val secret: Boolean = false, val optional: Boolean = false, val lines: Int = 1)
data class Toggle(val label: String, val initial: Boolean = false)

sealed interface Dialog {
    data class Form(
        val title: String,
        val fields: List<Field> = emptyList(),
        val toggles: List<Toggle> = emptyList(),
        val note: String = "",
        val confirm: String = "OK",
        val onSubmit: (List<String>, List<Boolean>) -> Unit,
    ) : Dialog

    data class Choice(val title: String, val options: List<String>, val onPick: (Int?) -> Unit) : Dialog
    data class Message(val title: String, val body: String) : Dialog
}

@Composable
fun DialogHost(dialog: Dialog?, dismiss: () -> Unit) {
    when (dialog) {
        null -> {}
        is Dialog.Message -> AlertDialog(
            onDismissRequest = dismiss,
            confirmButton = { TextButton(dismiss) { Text("Close") } },
            icon = { Mark(Mood.WORRIED, Modifier.size(48.dp)) },
            title = { Text(dialog.title) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(dialog.body) } },
        )
        is Dialog.Choice -> {
            val cancel = { dismiss(); dialog.onPick(null) }
            AlertDialog(
                onDismissRequest = cancel,
                confirmButton = { TextButton(cancel) { Text("Cancel") } },
                title = { Text(dialog.title) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        dialog.options.forEachIndexed { i, option ->
                            Text(option, Modifier.fillMaxWidth().clickable { dismiss(); dialog.onPick(i) }.padding(vertical = 14.dp))
                        }
                    }
                },
            )
        }
        is Dialog.Form -> key(dialog) { FormDialog(dialog, dismiss) }
    }
}

@Composable
private fun FormDialog(form: Dialog.Form, dismiss: () -> Unit) {
    val values = remember { form.fields.map { mutableStateOf(it.initial) } }
    val checks = remember { form.toggles.map { mutableStateOf(it.initial) } }
    val valid = form.fields.indices.all { form.fields[it].optional || values[it].value.isNotBlank() }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(form.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (form.note.isNotEmpty()) Text(form.note, Modifier.padding(bottom = 8.dp))
                form.fields.forEachIndexed { i, f ->
                    OutlinedTextField(
                        values[i].value, { values[i].value = it },
                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        label = { Text(f.label) },
                        singleLine = f.lines == 1,
                        minLines = f.lines,
                        visualTransformation = if (f.secret) PasswordVisualTransformation() else VisualTransformation.None,
                    )
                }
                form.toggles.forEachIndexed { i, t ->
                    Row(Modifier.fillMaxWidth().clickable { checks[i].value = !checks[i].value }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checks[i].value, { checks[i].value = it })
                        Text(t.label)
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ dismiss(); form.onSubmit(values.map { it.value }, checks.map { it.value }) }, enabled = valid) { Text(form.confirm) }
        },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
    )
}
