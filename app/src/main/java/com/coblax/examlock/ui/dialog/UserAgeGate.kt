package com.coblax.examlock.ui.dialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.coblax.examlock.i18n.tr
import com.coblax.examlock.persistence.UserAgeGroup
import com.coblax.examlock.platform.openExternalUrl

internal const val PrivacyPolicyUrl = "https://coblax.github.io/CBX-Lock-Android/"

@Composable
internal fun UserAgeGate(onContinue: (UserAgeGroup, Boolean) -> Unit) {
    var selected by remember { mutableStateOf(UserAgeGroup.Unknown) }
    var rememberOnDevice by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Surface(modifier = Modifier.fillMaxSize().testTag("user_age_gate")) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                tr("User age group", "Kelompok usia pengguna"),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                tr(
                    "Select the age group of the person using this device for this session.",
                    "Pilih kelompok usia orang yang memakai perangkat ini pada sesi ini."
                ),
                textAlign = TextAlign.Justify,
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
            )
            Text(
                tr(
                    "CBX checks device security and clipboard changes. Exams with an area restriction also use location. The school's portal processes participation and can receive exam security events. CBX sends Telegram diagnostics when you request help and confirm. A parent, guardian, or authorized school representative should assist minors.",
                    "CBX memeriksa keamanan perangkat dan perubahan clipboard. Ujian dengan batas area juga memakai lokasi. Portal sekolah memproses pengerjaan ujian dan dapat menerima catatan keamanan ujian. CBX mengirim diagnostik Telegram saat Anda meminta bantuan dan menyetujuinya. Orang tua, wali, atau perwakilan sekolah yang berwenang perlu mendampingi peserta di bawah umur."
                ),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Justify,
                modifier = Modifier.fillMaxWidth()
            )
            Column(modifier = Modifier.selectableGroup()) {
                listOf(UserAgeGroup.Under13, UserAgeGroup.Age13AndOver).forEach { group ->
                    Row(
                        modifier = Modifier.fillMaxWidth().selectable(
                            selected = selected == group,
                            role = Role.RadioButton,
                            onClick = { selected = group }
                        ).padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected == group, onClick = null)
                        Text(
                            if (group == UserAgeGroup.Under13) tr("Under 13", "Di bawah 13 tahun")
                            else tr("13 or older", "13 tahun atau lebih"),
                            modifier = Modifier.padding(start = 12.dp)
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().toggleable(
                    value = rememberOnDevice,
                    role = Role.Checkbox,
                    onValueChange = { rememberOnDevice = it }
                ).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(checked = rememberOnDevice, onCheckedChange = null)
                Text(
                    tr("Remember my choice on this device", "Ingat pilihan di perangkat ini"),
                    modifier = Modifier.padding(start = 12.dp)
                )
            }
            Text(
                tr(
                    "For a shared phone, use Change user / age group in Settings before handing it to someone else. Telegram reporting consent is separate.",
                    "Untuk HP bersama, pilih Ganti pengguna / kelompok usia di Pengaturan sebelum dipakai orang lain. Persetujuan laporan Telegram tetap terpisah."
                ),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Justify,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { onContinue(selected, rememberOnDevice) },
                enabled = selected != UserAgeGroup.Unknown,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
            ) { Text(tr("Continue", "Lanjutkan")) }
            TextButton(onClick = { openExternalUrl(context, PrivacyPolicyUrl) }) {
                Text(tr("Privacy policy", "Kebijakan privasi"))
            }
        }
    }
}
