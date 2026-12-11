package ar.edu.dai.robotmonitor.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ar.edu.dai.robotmonitor.data.FlotaLocal
import ar.edu.dai.robotmonitor.data.OperatorRepository
import ar.edu.dai.robotmonitor.data.Robot
import ar.edu.dai.robotmonitor.data.RobotRepository
import ar.edu.dai.robotmonitor.data.motivoBloqueo
import ar.edu.dai.robotmonitor.local.RobotDatabase
import ar.edu.dai.robotmonitor.mock.MockSettings
import ar.edu.dai.robotmonitor.mock.OperatorSource
import ar.edu.dai.robotmonitor.remote.ApiClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException

/** Resultado de la última solicitud operativa de un robot. Vive en el ViewModel (no se persiste). */
sealed interface Solicitud {
    data object EnCurso : Solicitud
    /** El gateway la aceptó; no demuestra que el robot la haya ejecutado. */
    data class Aceptada(val detalle: String) : Solicitud
    data class Rechazada(val detalle: String) : Solicitud
    /** Falla de comunicación: no se sabe si llegó. No se reenvía automáticamente. */
    data class Desconocida(val causa: String) : Solicitud
}

/** Un robot listo para dibujar: datos + reglas ya evaluadas por el ViewModel. */
data class RobotItem(
    val robot: Robot,
    val antiguedadSeg: Long,
    val motivoBloqueo: String?,
    val solicitud: Solicitud?
)

/** Estados excluyentes de la flota. "Error con datos" = Vacia/ConDatos con error != null. */
sealed interface FlotaUiState {
    /** Nunca hubo una consulta exitosa y todavía no hay un error. */
    data object CargaInicial : FlotaUiState

    /** Nunca hubo una consulta exitosa y la última falló: no hay nada para mostrar. */
    data class ErrorSinDatos(val error: String) : FlotaUiState

    /** La última consulta exitosa devolvió una lista vacía. */
    data class VaciaConfirmada(val ultimaConsultaOk: Long, val error: String?) : FlotaUiState

    /**
     * Hay robots guardados; si error != null, son los últimos datos válidos.
     * [visibles] ya tiene aplicados el filtro y la búsqueda; [total] es la flota completa.
     */
    data class ConDatos(
        val visibles: List<RobotItem>,
        val total: Int,
        val ultimaConsultaOk: Long,
        val error: String?
    ) : FlotaUiState
}

enum class Filtro { TODOS, CRITICOS }

/** Estado que coexiste con el de la flota. */
data class RobotUiState(
    val cargando: Boolean = false,
    val errorConsulta: String? = null,
    /** Última acción no permitida (validación al procesar la acción). */
    val aviso: String? = null,
    val operadorCargando: Boolean = false,
    val operadorMensaje: String = "Sin consulta"
)

class RobotViewModel(
    private val robotRepository: RobotRepository,
    private val operatorRepository: OperatorRepository,
    private val savedState: SavedStateHandle
) : ViewModel() {

    private val _uiState = MutableStateFlow(RobotUiState())
    val uiState: StateFlow<RobotUiState> = _uiState.asStateFlow()

    // En SavedStateHandle: sobreviven a la rotación (y a la recreación de la Activity).
    val busqueda: StateFlow<String> = savedState.getStateFlow(KEY_BUSQUEDA, "")
    val filtro: StateFlow<Filtro> = savedState.getStateFlow(KEY_FILTRO, Filtro.TODOS)

    /** Solicitudes por id de robot. Sobreviven mientras el ViewModel esté vivo. */
    private val _solicitudes = MutableStateFlow<Map<String, Solicitud>>(emptyMap())

    /** Última flota de Room, siempre disponible para validar acciones. null = todavía no se leyó. */
    private val flotaLocal: StateFlow<FlotaLocal?> =
        robotRepository.flota.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Hace que la antigüedad de la telemetría (y el botón) se reevalúen cada segundo. */
    private val reloj = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(1_000)
        }
    }

    // Se recalcula ante cambios de flota, error, filtro, búsqueda, solicitudes o el paso del tiempo.
    val flotaState: StateFlow<FlotaUiState> = combine(
        combine(flotaLocal.filterNotNull(), _uiState.map { it.errorConsulta }.distinctUntilChanged(), ::Pair),
        combine(filtro, busqueda, ::Pair),
        _solicitudes,
        reloj
    ) { (local, error), (filtro, busqueda), solicitudes, ahora ->
        aEstado(local, error, filtro, busqueda, solicitudes, ahora)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FlotaUiState.CargaInicial)

    init {
        // Carga inicial una sola vez por ViewModel: no se repite al recomponer ni al rotar.
        actualizar()
    }

    fun onBusquedaChange(texto: String) {
        savedState[KEY_BUSQUEDA] = texto
    }

    fun onFiltroChange(nuevo: Filtro) {
        savedState[KEY_FILTRO] = nuevo
    }

    fun actualizar() {
        if (_uiState.value.cargando) return
        _uiState.update { it.copy(cargando = true, errorConsulta = null) }
        viewModelScope.launch {
            try {
                robotRepository.actualizar()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Room no se toca: se conserva la última flota válida.
                _uiState.update { it.copy(errorConsulta = mensajeDeError(e)) }
            } finally {
                _uiState.update { it.copy(cargando = false) }
            }
        }
    }

    /**
     * Valida de nuevo al procesar la acción (no alcanza con deshabilitar el botón).
     * Se ejecuta en el hilo principal: la verificación y el paso a EnCurso son atómicos,
     * así dos toques seguidos no generan solicitudes duplicadas.
     */
    fun solicitar(id: String) {
        val robot = flotaLocal.value?.robots?.find { it.id == id }
        val enCurso = _solicitudes.value[id] == Solicitud.EnCurso
        val motivo = if (robot == null) "Robot $id inexistente en la flota"
        else motivoBloqueo(robot, System.currentTimeMillis(), enCurso)
        if (motivo != null) {
            _uiState.update { it.copy(aviso = "No se envió la solicitud para $id: $motivo") }
            return
        }
        _uiState.update { it.copy(aviso = null) }
        _solicitudes.update { it + (id to Solicitud.EnCurso) }
        viewModelScope.launch {
            val resultado = try {
                val reply = robotRepository.solicitarOperacion(id)
                if (reply.accepted) Solicitud.Aceptada(reply.detail) else Solicitud.Rechazada(reply.detail)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Solicitud.Desconocida(mensajeDeError(e))
            }
            _solicitudes.update { it + (id to resultado) }
        }
    }

    fun consultarOperador() {
        if (_uiState.value.operadorCargando) return
        _uiState.update { it.copy(operadorCargando = true, operadorMensaje = "Consultando operador...") }
        viewModelScope.launch {
            try {
                val r = operatorRepository.consultarOperador()
                val origen = if (r.source == OperatorSource.PUBLIC) "HTTPS público" else "Mock local"
                _uiState.update { it.copy(operadorMensaje = "$origen: ${r.operator.name} (${r.operator.username})") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(operadorMensaje = "No se pudo consultar el operador.") }
            } finally {
                _uiState.update { it.copy(operadorCargando = false) }
            }
        }
    }

    private fun aEstado(
        local: FlotaLocal,
        error: String?,
        filtro: Filtro,
        busqueda: String,
        solicitudes: Map<String, Solicitud>,
        ahora: Long
    ): FlotaUiState {
        val ultima = local.ultimaConsultaOk
        return when {
            ultima == null && error != null -> FlotaUiState.ErrorSinDatos(error)
            ultima == null -> FlotaUiState.CargaInicial
            local.robots.isEmpty() -> FlotaUiState.VaciaConfirmada(ultima, error)
            else -> {
                val visibles = local.robots
                    .filter { filtro == Filtro.TODOS || it.esCritico }
                    .filter { it.name.contains(busqueda, ignoreCase = true) || it.id.contains(busqueda, ignoreCase = true) }
                    .map { robot ->
                        val solicitud = solicitudes[robot.id]
                        RobotItem(
                            robot = robot,
                            antiguedadSeg = ((ahora - robot.updatedAt) / 1000).coerceAtLeast(0),
                            motivoBloqueo = motivoBloqueo(robot, ahora, solicitud == Solicitud.EnCurso),
                            solicitud = solicitud
                        )
                    }
                FlotaUiState.ConDatos(visibles, local.robots.size, ultima, error)
            }
        }
    }

    private fun mensajeDeError(e: Exception): String = when (e) {
        is HttpException -> "Error del servidor (HTTP ${e.code()})"
        is SocketTimeoutException -> "Tiempo de espera agotado"
        is IOException -> "Falla de comunicación: ${e.message}"
        else -> "Respuesta inválida: ${e.message}"
    }

    companion object {
        private const val KEY_BUSQUEDA = "busqueda"
        private const val KEY_FILTRO = "filtro"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY]!!
                val client = ApiClient(MockSettings(app))
                val dao = RobotDatabase.get(app).robotDao()
                RobotViewModel(
                    RobotRepository(client.api, dao),
                    OperatorRepository(client),
                    createSavedStateHandle()
                )
            }
        }
    }
}
