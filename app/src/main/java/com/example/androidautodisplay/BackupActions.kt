package com.example.androidautodisplay

import android.net.Uri
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class BackupActions(
    private val activity: AppCompatActivity,
    private val onRestored: () -> Unit,
    private val projecting: () -> Boolean
) {
    private val store by lazy { FuelLog(activity) }
    private val create = activity.registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) activity.lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val backup = store.snapshot()
                    val bytes = backup.encode()
                    requireNotNull(activity.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                    check(load(uri) == backup)
                }.isSuccess
            }
            message(if (saved) "Respaldo verificado." else "No se pudo verificar el respaldo. Conserva los datos originales.")
        }
    }
    private val open = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) activity.lifecycleScope.launch {
            val backup = withContext(Dispatchers.IO) { runCatching { load(uri) }.getOrNull() }
            if (backup == null) message("Archivo ilegible, dañado o incompatible.")
            else if (!activity.isFinishing) confirm(backup)
        }
    }

    fun export() = choose { create.launch("BV-Launcher-${System.currentTimeMillis()}.bvbackup") }
    fun importFile() = choose { open.launch(arrayOf("*/*")) }

    private fun choose(action: () -> Unit) {
        runCatching(action).onFailure { message("No se pudo abrir el selector de archivos.") }
    }

    private fun load(uri: Uri) =
        requireNotNull(activity.contentResolver.openInputStream(uri)).use { LauncherBackup.read(it) }

    private fun confirm(backup: LauncherBackup) {
        AlertDialog.Builder(activity)
            .setTitle("Respaldo válido · ${backup.fuel.size} cargas")
            .setMessage("Se reemplazarán los ajustes del tablero, iluminación, proyección y todo el historial. " +
                "Los ajustes ausentes volverán a sus valores iniciales. Usa solo archivos de confianza.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Restaurar") { _, _ ->
                if (projecting()) message("Desconecta Android Auto antes de restaurar.")
                else runCatching { store.restore(backup) }
                    .onSuccess {
                        message("Respaldo restaurado.")
                        onRestored()
                    }
                    .onFailure { message("Error al guardar. Comprueba el almacenamiento antes de continuar.") }
            }.show()
    }

    private fun message(text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
}
