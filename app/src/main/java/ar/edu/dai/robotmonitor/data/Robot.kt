package ar.edu.dai.robotmonitor.data

import ar.edu.dai.robotmonitor.local.RobotEntity
import ar.edu.dai.robotmonitor.remote.RobotDto

/** Modelo que consume la UI, independiente de Retrofit y de Room. */
data class Robot(
    val id: String,
    val name: String,
    val sector: String,
    val battery: Int,
    val status: String,
    val updatedAt: Long
) {
    /** Condición crítica: estado ERROR o batería estrictamente inferior al 20%. */
    val esCritico: Boolean get() = status == "ERROR" || battery < 20
}

/** Lo que hay guardado localmente. ultimaConsultaOk == null: nunca hubo una consulta exitosa. */
data class FlotaLocal(val robots: List<Robot>, val ultimaConsultaOk: Long?)

fun RobotDto.toEntity() = RobotEntity(id, name, sector, battery, status, updatedAt)

fun RobotEntity.toRobot() = Robot(id, name, sector, battery, status, updatedAt)
