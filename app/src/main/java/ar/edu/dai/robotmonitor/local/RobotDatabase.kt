package ar.edu.dai.robotmonitor.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "robots")
data class RobotEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sector: String,
    val battery: Int,
    val status: String,
    val updatedAt: Long
)

/**
 * Fila única con el instante de la última consulta exitosa. Permite distinguir, incluso
 * después de la muerte del proceso, "nunca se consultó" de "flota vacía confirmada".
 */
@Entity(tableName = "sync")
data class SyncEntity(
    @PrimaryKey val id: Int = 0,
    val ultimaConsultaOk: Long
)

@Dao
abstract class RobotDao {
    /**
     * Se observa solo la fila de sync: se reescribe en cada reemplazo, en la misma transacción
     * que los robots, así que emite una vez por cada flota nueva ya confirmada.
     */
    @Query("SELECT * FROM sync WHERE id = 0")
    abstract fun observarSync(): Flow<SyncEntity?>

    @Query("SELECT * FROM robots ORDER BY id")
    protected abstract suspend fun obtenerTodos(): List<RobotEntity>

    @Query("SELECT * FROM sync WHERE id = 0")
    protected abstract suspend fun obtenerSync(): SyncEntity?

    /** Lectura consistente: robots y marca de consulta salen del mismo estado de la base. */
    @Transaction
    open suspend fun leerFlota(): Pair<List<RobotEntity>, SyncEntity?> = obtenerTodos() to obtenerSync()

    @Query("DELETE FROM robots")
    protected abstract suspend fun eliminarTodos()

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun insertarTodos(robots: List<RobotEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun guardarSync(sync: SyncEntity)

    /**
     * Reemplazo atómico: si algo falla (por ejemplo, ids duplicados → ABORT),
     * se revierte todo y queda la última flota válida.
     */
    @Transaction
    open suspend fun reemplazarFlota(robots: List<RobotEntity>, instante: Long) {
        eliminarTodos()
        insertarTodos(robots)
        guardarSync(SyncEntity(ultimaConsultaOk = instante))
    }
}

@Database(entities = [RobotEntity::class, SyncEntity::class], version = 1, exportSchema = false)
abstract class RobotDatabase : RoomDatabase() {
    abstract fun robotDao(): RobotDao

    companion object {
        @Volatile private var instance: RobotDatabase? = null
        fun get(context: Context): RobotDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext,
                RobotDatabase::class.java, "robots.db").build().also { instance = it }
        }
    }
}
