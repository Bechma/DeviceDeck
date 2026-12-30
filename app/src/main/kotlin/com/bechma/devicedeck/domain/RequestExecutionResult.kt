package com.bechma.devicedeck.domain

sealed interface RequestExecutionResult {
    data class Success(val message: String) : RequestExecutionResult
    data class Failure(val message: String, val cause: Throwable? = null) : RequestExecutionResult
}
