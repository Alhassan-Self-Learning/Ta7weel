package com.ta7weel.source.api

import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.network.AddressGuard

/** Lets nothing through to a site that does not allow downloads, or into a private network. */
class LinkGuard(private val classifier: () -> LinkClassifier) : AddressGuard {
    override fun refuse(address: String): ErrorCode? {
        // What cannot be read in only one way is not contacted either.
        val link = Link.parse(address) ?: return ErrorCode.LinkExpired
        return when (classifier().classify(link)) {
            is LinkRoute.HandOff -> ErrorCode.RestrictedPlatform
            LinkRoute.PrivateNetwork -> ErrorCode.PrivateAddress
            is LinkRoute.Open, LinkRoute.Direct -> null
        }
    }
}
