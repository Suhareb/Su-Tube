package com.decio.skipii

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Opens the sign-in page, to add an account. Provided by the shell. */
val LocalSignIn = staticCompositionLocalOf<() -> Unit> { {} }

/** What the app does after the active account changed: its lists are read again for the new one. Provided by the shell. */
val LocalAccountChanged = staticCompositionLocalOf<() -> Unit> { {} }

/** The accounts signed in: the active one marked, the others a tap away, and a way to add one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSwitcherSheet(onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val changed = LocalAccountChanged.current
    val signIn = LocalSignIn.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surfaceContainerLow,
    ) {
        Text(
            stringResource(R.string.accounts_title),
            fontFamily = RoundedHeavy, fontWeight = FontWeight.ExtraBold, fontSize = 21.sp,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
        Account.profile?.let { p -> AccountSheetRow(p, current = true, onClick = onDismiss, onRemove = null) }
        Account.others.forEach { other ->
            AccountSheetRow(
                other.profile, current = false,
                onClick = { Account.switchTo(other.id); changed(); onDismiss() },
                onRemove = { Account.removeOther(other.id) },
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .pressable(pressedScale = 0.98f) { onDismiss(); signIn() }
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PersonAdd, null, tint = c.primary, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(14.dp))
            Text(stringResource(R.string.accounts_add), fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = c.primary)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun AccountSheetRow(profile: Profile, current: Boolean, onClick: () -> Unit, onRemove: (() -> Unit)?) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .pressable(pressedScale = 0.98f, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelAvatar(profile.avatar, profile.name, size = 44)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(profile.name, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            profile.handle?.let { Text(it, color = c.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (current) {
            Icon(Icons.Rounded.Check, stringResource(R.string.accounts_active), tint = c.primary)
        } else if (onRemove != null) {
            Box(Modifier.size(40.dp).pressable(onClick = onRemove), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, stringResource(R.string.accounts_remove), tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
    }
}
