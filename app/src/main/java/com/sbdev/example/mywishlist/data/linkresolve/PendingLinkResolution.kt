package com.sbdev.example.mywishlist.data.linkresolve

import com.sbdev.example.mywishlist.domain.repository.WishItemRepository
import com.sbdev.example.mywishlist.domain.url.LinkIdentity
import com.sbdev.example.mywishlist.domain.url.LinkResolver
import com.sbdev.example.mywishlist.domain.url.ProductUrlNormalizer
import com.sbdev.example.mywishlist.domain.url.ResolveResult

/**
 * Resolves one item's short link and stores the resulting identity. Kept free of WorkManager so it
 * can be unit-tested; [LinkResolutionWorker] only maps [Outcome] to a work result.
 */
class PendingLinkResolution(
    private val items: WishItemRepository,
    private val resolver: LinkResolver,
) {
    enum class Outcome { DONE, RETRY }

    /**
     * @param attempt zero-based attempt number. After [MAX_ATTEMPTS] retryable failures, or on a
     *   permanent failure, the cleaned short link is stored as a best-effort identity so a dead
     *   link doesn't keep using the network.
     */
    suspend fun process(itemId: Long, attempt: Int): Outcome {
        val item = items.getItem(itemId) ?: return Outcome.DONE
        val link = item.link
        if (link.isBlank()) return Outcome.DONE

        if (!ProductUrlNormalizer.isShortLink(link)) {
            // Not (or no longer) a short link: make sure it has its normal identity.
            if (item.normalizedUrl == null) items.updateLinkIdentity(itemId, link, LinkIdentity.of(link))
            return Outcome.DONE
        }
        val stored = item.normalizedUrl
        if (stored != null && !ProductUrlNormalizer.isShortLink(stored)) return Outcome.DONE // already resolved

        val identity = when (val result = resolver.resolve(link)) {
            is ResolveResult.Resolved -> LinkIdentity.cleaned(result.url).takeUnless { it.isPending }
                ?: LinkIdentity.cleaned(link)
            ResolveResult.Retryable ->
                if (attempt + 1 < MAX_ATTEMPTS) return Outcome.RETRY else LinkIdentity.cleaned(link)
            ResolveResult.Permanent -> LinkIdentity.cleaned(link)
        }
        // Only applies if the link wasn't edited meanwhile.
        items.updateLinkIdentity(itemId, link, identity)
        return Outcome.DONE
    }

    companion object {
        const val MAX_ATTEMPTS = 5
    }
}
