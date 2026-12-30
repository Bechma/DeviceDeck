package com.bechma.devicedeck.domain

import kotlin.reflect.KClass

interface DeviceRequestHandler<T : DeviceRequest> {
    val requestType: KClass<T>
    suspend fun execute(device: Device, request: T): RequestExecutionResult
}

class DeviceRequestDispatcher(
    handlers: List<DeviceRequestHandler<out DeviceRequest>>,
) {
    private val handlerMap: Map<KClass<out DeviceRequest>, DeviceRequestHandler<out DeviceRequest>> =
        handlers.associateBy { it.requestType }

    @Suppress("UNCHECKED_CAST")
    suspend fun dispatch(device: Device, request: DeviceRequest): RequestExecutionResult {
        val handler = handlerMap[request::class] as? DeviceRequestHandler<DeviceRequest>
            ?: return RequestExecutionResult.Failure(
                "No handler registered for request type ${request.typeLabel}.",
            )
        return handler.execute(device, request)
    }
}
