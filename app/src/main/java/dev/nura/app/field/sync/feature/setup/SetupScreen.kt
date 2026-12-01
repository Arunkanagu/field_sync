package dev.nura.app.field.sync.feature.setup

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nura.app.field.sync.R
import dev.nura.app.field.sync.domain.model.Role
import dev.nura.app.field.sync.ui.components.IconBadge
import dev.nura.app.field.sync.ui.components.InlineError
import dev.nura.app.field.sync.ui.components.LightStatusBarIcons
import dev.nura.app.field.sync.ui.components.appTextFieldColors
import dev.nura.app.field.sync.ui.components.icon
import dev.nura.app.field.sync.ui.theme.FieldSyncColors

/** First start: who uses this phone and what it is for. No account, no password. */
@Composable
fun SetupScreen(viewModel: SetupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val ext = FieldSyncColors.extended
    LightStatusBarIcons()

    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // Shrink the viewport above the keyboard first, so the focused field scrolls into view.
            .imePadding()
            .verticalScroll(rememberScrollState()),
    ) {
        // Brand header
        Column(
            Modifier
                .fillMaxWidth()
                .background(ext.header)
                .statusBarsPadding()
                .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 40.dp),
        ) {
            IconBadge(R.drawable.ic_restaurant, container = ext.brandMark, tint = ext.onBrandMark, size = 52.dp)
            Spacer(Modifier.height(20.dp))
            Text(
                "Welcome to TableSync",
                style = MaterialTheme.typography.headlineMedium,
                color = ext.onHeader,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                "Set up this phone in a few seconds. No account or password, and nothing goes over the internet.",
                style = MaterialTheme.typography.bodyLarge,
                color = ext.onHeader.copy(alpha = 0.88f),
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .padding(top = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            StepLabel(1, "This phone")
            OutlinedTextField(
                value = state.deviceCode,
                onValueChange = {},
                readOnly = true,
                label = { Text("Device name") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_phone_link), contentDescription = null) },
                trailingIcon = { Icon(painterResource(R.drawable.ic_lock), contentDescription = "Cannot be edited") },
                supportingText = { Text("Created automatically and unique to this phone. Other phones see it when you link.") },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                colors = appTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )

            StepLabel(2, "Your name")
            OutlinedTextField(
                value = state.name,
                onValueChange = viewModel::setName,
                label = { Text("Your name") },
                placeholder = { Text("e.g. Priya") },
                supportingText = { Text("Shown on the orders you take or update.") },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                colors = appTextFieldColors(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth(),
            )

            StepLabel(3, "This phone is for")
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(Role.WAITER, Role.KITCHEN, Role.ADMIN).forEach { role ->
                    RoleCard(role, selected = state.role == role, onSelect = { viewModel.setRole(role) })
                }
            }

            state.error?.let { InlineError(it) }

            Button(
                onClick = viewModel::start,
                enabled = state.canStart,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                if (state.saving) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Text(state.role?.let { "Start as ${it.displayName}" } ?: "Choose a role to start", style = MaterialTheme.typography.titleMedium)
                }
            }
            Text(
                "The role can only be changed by resetting this phone in Settings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally).navigationBarsPadding().padding(bottom = 24.dp),
            )
        }
    }
    // Keeps the light status-bar icons readable once the sienna header scrolls away.
    Box(Modifier.fillMaxWidth().background(ext.header).statusBarsPadding())
    }
}

@Composable
private fun StepLabel(number: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.size(24.dp).background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraLarge),
            contentAlignment = Alignment.Center,
        ) {
            Text(number.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary)
        }
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
    }
}

@Composable
private fun RoleCard(role: Role, selected: Boolean, onSelect: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (selected) scheme.primaryContainer else FieldSyncColors.extended.card,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) scheme.primary else scheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = SemanticsRole.RadioButton),
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconBadge(
                role.icon,
                container = if (selected) scheme.primary else scheme.primaryContainer,
                tint = if (selected) scheme.onPrimary else scheme.primary,
                size = 48.dp,
            )
            Column(Modifier.weight(1f)) {
                Text(role.displayName, style = MaterialTheme.typography.titleMedium, color = if (selected) scheme.onPrimaryContainer else scheme.onSurface)
                Text(
                    role.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                )
            }
            if (selected) {
                Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, tint = scheme.primary)
            }
        }
    }
}
