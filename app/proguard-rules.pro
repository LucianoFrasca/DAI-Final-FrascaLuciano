# Gson utiliza reflexión para estos DTO de contrato HTTP.
-keep class ar.edu.dai.robotmonitor.remote.RobotDto { *; }
-keep class ar.edu.dai.robotmonitor.remote.OperationReply { *; }
-keep class ar.edu.dai.robotmonitor.remote.OperatorDto { *; }

# lifecycle-runtime-compose 2.8.3 obtiene LocalLifecycleOwner de Compose UI 1.6 por reflexión;
# sin esto, collectAsStateWithLifecycle falla en Release ("LocalLifecycleOwner not present").
-keep class androidx.compose.ui.platform.AndroidCompositionLocals_androidKt {
    *** getLocalLifecycleOwner();
}
