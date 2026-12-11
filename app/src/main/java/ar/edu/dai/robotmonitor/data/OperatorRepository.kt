package ar.edu.dai.robotmonitor.data

import ar.edu.dai.robotmonitor.mock.OperatorSource
import ar.edu.dai.robotmonitor.remote.ApiClient
import ar.edu.dai.robotmonitor.remote.OperatorDto

data class OperatorResult(val source: OperatorSource, val operator: OperatorDto)

/**
 * Consulta auxiliar del directorio de operadores. El origen (HTTPS público o mock local)
 * lo decide mock_config.json en cada llamada; no hay fallback automático entre ambos.
 */
class OperatorRepository(private val client: ApiClient) {

    suspend fun consultarOperador(): OperatorResult {
        val source = client.operatorSource()
        val api = if (source == OperatorSource.PUBLIC) client.publicOperator else client.mockOperator
        return OperatorResult(source, api.consultarOperador())
    }
}
