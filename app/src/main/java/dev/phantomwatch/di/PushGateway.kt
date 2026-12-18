package dev.phantomwatch.di

internal interface PushGateway {
    fun refreshRegistration()

    fun setReleasesTopic(on: Boolean)
}
