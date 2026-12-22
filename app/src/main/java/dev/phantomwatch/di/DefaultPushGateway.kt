package dev.phantomwatch.di

import dev.phantomwatch.core.Push

internal class DefaultPushGateway : PushGateway {
    override fun refreshRegistration() = Push.refreshRegistration()

    override fun setReleasesTopic(on: Boolean) = Push.setReleasesTopic(on)
}
