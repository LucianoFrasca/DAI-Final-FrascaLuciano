package ar.edu.dai.robotmonitor.data

import ar.edu.dai.robotmonitor.local.RobotDao
import ar.edu.dai.robotmonitor.remote.OperationReply
import ar.edu.dai.robotmonitor.remote.RobotApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Room es la fuente de verdad de la flota: la UI observa [flota] y la red solo escribe en Room.
 * La UI y el ViewModel no conocen Retrofit ni Room.
 */
class RobotRepository(
    private val api: RobotApi,
    private val dao: RobotDao
) {

    // Cada cambio de la fila sync = un reemplazo completo ya confirmado; ahí se relee todo junto.
    val flota: Flow<FlotaLocal> = dao.observarSync().map {
        val (robots, sync) = dao.leerFlota()
        FlotaLocal(robots.map { r -> r.toRobot() }, sync?.ultimaConsultaOk)
    }

    /**
     * Cada respuesta exitosa es la flota completa (una lista vacía = flota vacía).
     * Si la consulta o el guardado fallan, se propaga la excepción y Room no cambia.
     */
    suspend fun actualizar() {
        val robots = api.obtenerRobots()
        dao.reemplazarFlota(robots.map { it.toEntity() }, System.currentTimeMillis())
    }

    suspend fun solicitarOperacion(id: String): OperationReply = api.solicitarOperacion(id)
}
