package com.milan.b01.data

/**
 * 基于墙钟的展示/裁决 TTL。
 *
 * 统一要求 `now >= atMs`：用户把系统时间往回调后，`now - atMs` 会变成负数，
 * 旧实现里这个负数永远 `<= ttl`，pending/uncertain/effect 就会长期不失效。
 * 这里把“时间戳在未来”当作不可信，直接判过期。
 */
internal object StatusTtl {
    fun isFresh(nowMs: Long, atMs: Long, ttlMs: Long): Boolean =
        atMs > 0L && nowMs >= atMs && nowMs - atMs <= ttlMs
}
