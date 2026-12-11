package ar.edu.dai.robotmonitor.data

const val BATERIA_MINIMA = 20
const val ANTIGUEDAD_MAXIMA_MS = 30_000L

/**
 * Reglas para iniciar una solicitud operativa. Devuelve el motivo por el que NO se permite,
 * o null si se cumplen las cuatro condiciones a la vez. La usan tanto la UI (botón y motivo)
 * como el ViewModel al procesar la acción.
 */
fun motivoBloqueo(robot: Robot, ahora: Long, solicitudEnCurso: Boolean): String? {
    val antiguedadMs = ahora - robot.updatedAt
    return when {
        solicitudEnCurso -> "Ya hay una solicitud en curso para este robot"
        robot.status != "IDLE" -> "Estado ${robot.status}: se requiere IDLE"
        robot.battery < BATERIA_MINIMA -> "Batería ${robot.battery}%: se requiere al menos $BATERIA_MINIMA%"
        antiguedadMs > ANTIGUEDAD_MAXIMA_MS ->
            "Telemetría de ${antiguedadMs / 1000} s (máximo ${ANTIGUEDAD_MAXIMA_MS / 1000} s): actualice la flota"
        else -> null
    }
}
