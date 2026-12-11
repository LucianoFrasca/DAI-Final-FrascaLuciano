package ar.edu.dai.robotmonitor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Recolecta el estado respetando el ciclo de vida y delega las acciones al ViewModel. */
@Composable
fun RobotScreen(viewModel: RobotViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val flota by viewModel.flotaState.collectAsStateWithLifecycle()
    val busqueda by viewModel.busqueda.collectAsStateWithLifecycle()
    val filtro by viewModel.filtro.collectAsStateWithLifecycle()
    RobotContent(
        state = state,
        flota = flota,
        busqueda = busqueda,
        filtro = filtro,
        onBusquedaChange = viewModel::onBusquedaChange,
        onFiltroChange = viewModel::onFiltroChange,
        onActualizar = viewModel::actualizar,
        onSolicitar = viewModel::solicitar,
        onConsultarOperador = viewModel::consultarOperador
    )
}

@Composable
private fun RobotContent(
    state: RobotUiState,
    flota: FlotaUiState,
    busqueda: String,
    filtro: Filtro,
    onBusquedaChange: (String) -> Unit,
    onFiltroChange: (Filtro) -> Unit,
    onActualizar: () -> Unit,
    onSolicitar: (String) -> Unit,
    onConsultarOperador: () -> Unit
) {
    Scaffold { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text("Robot Operations Monitor", style = MaterialTheme.typography.headlineSmall)
                Text("DAI · Final práctico", style = MaterialTheme.typography.labelMedium)
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Operador", style = MaterialTheme.typography.titleSmall)
                        OutlinedButton(onClick = onConsultarOperador,
                            enabled = !state.operadorCargando) { Text("Consultar operador") }
                        if (state.operadorCargando) LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(state.operadorMensaje, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                OutlinedTextField(value = busqueda, onValueChange = onBusquedaChange,
                    label = { Text("Buscar por nombre o ID") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = filtro == Filtro.TODOS,
                        onClick = { onFiltroChange(Filtro.TODOS) }, label = { Text("Todos") })
                    FilterChip(selected = filtro == Filtro.CRITICOS,
                        onClick = { onFiltroChange(Filtro.CRITICOS) },
                        label = { Text("Críticos (ERROR o batería < 20%)") })
                }
            }
            item {
                Button(onClick = onActualizar, enabled = !state.cargando,
                    modifier = Modifier.fillMaxWidth()) { Text("Actualizar") }
                if (state.cargando) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.aviso?.let { AvisoError(it) }
            }
            when (flota) {
                FlotaUiState.CargaInicial -> item {
                    Text("Cargando flota por primera vez...", style = MaterialTheme.typography.bodyLarge)
                }
                is FlotaUiState.ErrorSinDatos -> item {
                    AvisoError("No hay datos guardados. ${flota.error}. Pulse Actualizar para reintentar.")
                }
                is FlotaUiState.VaciaConfirmada -> {
                    flota.error?.let { item { AvisoError("No se pudo actualizar: $it.") } }
                    item {
                        Text("Flota vacía: la última consulta exitosa (${hora(flota.ultimaConsultaOk)}) " +
                            "no devolvió robots.", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                is FlotaUiState.ConDatos -> {
                    flota.error?.let {
                        item { AvisoError("No se pudo actualizar: $it. Se muestran los últimos datos guardados.") }
                    }
                    item {
                        Text("Robots: ${flota.visibles.size} de ${flota.total} · " +
                            "Última consulta exitosa: ${hora(flota.ultimaConsultaOk)}",
                            style = MaterialTheme.typography.titleMedium)
                    }
                    if (flota.visibles.isEmpty()) item {
                        Text(if (filtro == Filtro.CRITICOS) "Ningún robot en condición crítica."
                            else "Ningún robot coincide con la búsqueda.")
                    }
                    items(flota.visibles, key = { it.robot.id }) { item ->
                        RobotCard(item, onOperation = { onSolicitar(item.robot.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun AvisoError(texto: String) {
    Card(Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Text(texto, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
    }
}

@Composable
private fun ResultadoSolicitud(solicitud: Solicitud) {
    when (solicitud) {
        Solicitud.EnCurso -> {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Solicitud en curso: esperando respuesta del gateway.")
        }
        is Solicitud.Aceptada -> Text(
            "Solicitud aceptada: ${solicitud.detalle}. La aceptación no confirma que el robot la haya ejecutado.",
            color = MaterialTheme.colorScheme.primary)
        is Solicitud.Rechazada -> Text("Solicitud rechazada explícitamente: ${solicitud.detalle}.",
            color = MaterialTheme.colorScheme.error)
        is Solicitud.Desconocida -> Text(
            "Resultado desconocido (${solicitud.causa}). No se sabe si la solicitud llegó; " +
                "no se reenvía automáticamente. Verifique el estado antes de volver a solicitar.",
            color = MaterialTheme.colorScheme.tertiary)
    }
}

private fun hora(epochMs: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(epochMs))

@Composable
private fun RobotCard(item: RobotItem, onOperation: () -> Unit) {
    val robot = item.robot
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("${robot.id} · ${robot.name}", style = MaterialTheme.typography.titleMedium)
            Text("Sector: ${robot.sector}")
            Text("Batería: ${robot.battery}% · Estado: ${robot.status}")
            if (robot.esCritico) {
                Text("CONDICIÓN CRÍTICA", color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelLarge)
            }
            LinearProgressIndicator(progress = { (robot.battery / 100f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth())
            Text("Antigüedad de telemetría: ${item.antiguedadSeg} s", style = MaterialTheme.typography.bodySmall)
            Button(onClick = onOperation, enabled = item.motivoBloqueo == null,
                modifier = Modifier.fillMaxWidth()) {
                Text(if (item.solicitud == Solicitud.EnCurso) "Solicitud en curso..." else "Solicitar operación")
            }
            item.motivoBloqueo?.let {
                Text("No se puede solicitar: $it", color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
            item.solicitud?.let { ResultadoSolicitud(it) }
        }
    }
}
