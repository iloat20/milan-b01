package com.milan.b01.data

/**
 * 只读的“基础信号 + 少量补丁”视图。
 *
 * 控车乐观状态每次只改 1–7 个信号（锁、空调、车窗、后备箱等），旧实现用
 * `signals + patch` 复制整张原始信号表；车况动辄几百个 key，点击一次就分配一份
 * 完整 Map。这里把复制推迟到真正遍历 `entries` 的时候，`get` / `containsKey`
 * 始终 O(1)，点击路径不再随信号数量线性分配。
 *
 * 语义必须与 `LinkedHashMap(base).apply { putAll(patch) }` 完全一致：
 * - 补丁 key 覆盖基础值，补丁新增 key 追加在末尾；
 * - `entries` / `keys` / `values` / `size` / `equals` / `hashCode` 都按合并后的视图计算；
 * - 只读，不暴露可变集合。
 */
internal class SignalOverlay(
    private val base: Map<String, String>,
    private val patch: Map<String, String>,
) : AbstractMap<String, String>() {

    /**
     * 合并视图只在第一次遍历时构造一次；点击路径只读 `get` 时永远不会走到这里。
     *
     * 用默认的 SYNCHRONIZED：overlay 可能被状态轮询线程构造、被 UI/桌面线程遍历，
     * 懒初始化必须安全发布；只有第一次 entries/keys/values 会付一次锁成本。
     */
    private val merged: Map<String, String> by lazy {
        LinkedHashMap<String, String>(base.size + patch.size).apply {
            putAll(base)
            putAll(patch)
        }
    }

    override val entries: Set<Map.Entry<String, String>>
        get() = java.util.Collections.unmodifiableSet(merged.entries)

    override val keys: Set<String>
        get() = java.util.Collections.unmodifiableSet(merged.keys)

    override val values: Collection<String>
        get() = java.util.Collections.unmodifiableCollection(merged.values)

    override val size: Int
        get() = base.size + patch.keys.count { it !in base }

    override fun isEmpty(): Boolean = size == 0

    override fun containsKey(key: String): Boolean = patch.containsKey(key) || base.containsKey(key)

    override fun containsValue(value: String): Boolean = merged.containsValue(value)

    override fun get(key: String): String? =
        if (patch.containsKey(key)) patch[key] else base[key]
    companion object {
        /**
         * 小表直接复制：一次分配比多一层间接寻址更便宜；大表才用 overlay。
         *
         * 32 是经验阈值：常见车况信号在 100–400 个 key，点击路径会明显受益；
         * 单元测试里的小 map 仍走原来的 `+` 语义，避免改变测试对具体 Map 类型的假设。
         */
        private const val COPY_THRESHOLD = 32

        fun merge(base: Map<String, String>, patch: Map<String, String>): Map<String, String> =
            if (base.size < COPY_THRESHOLD) base + patch else SignalOverlay(base, patch)
    }
}
