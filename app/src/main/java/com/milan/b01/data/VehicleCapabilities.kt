package com.milan.b01.data

/**
 * 云端发布的车辆能力与账号权限。
 *
 * 这三个集合不是客户端自己编的车型矩阵：`abilities` 是车辆硬件/功能，
 * `rights` 是当前账号能下发的远程命令，`moduleRights` 是共享成员/模块权限。
 * 车辆列表接口没有返回时保持空集合，[known] 为 false——调用方必须把“未知”
 * 当成“还不能据此拒绝”，回退到信号存在性，而不是把所有按钮都隐藏。
 */
data class VehicleCapabilities(
    val abilities: Set<String> = emptySet(),
    val rights: Set<String> = emptySet(),
    val moduleRights: Set<String> = emptySet(),
    val funcConfig: Set<String> = emptySet(),
) {
    /*
     * 匹配用的词元在构造时归一化一次，而不是每次 `hasAbility()` 都 trim/lowercase 一遍：
     * ControlCatalog 在首页卡片的重组里按帧调用，旧写法等于每帧再分配一份 List。
     *
     * 能力侧合并 abilities + funcConfig，权限侧合并 rights + moduleRights —— 必须与
     * abilitiesKnown/rightsKnown 的口径一致。否则云端只给 funcConfig 时 known=true，
     * 而 hasAbility 恒 false，会把车本来有的遮阳帘/电池预热误判成“不支持”而硬拒绝。
     */
    private val abilityTokens = normalize(abilities, funcConfig)
    private val rightTokens = normalize(rights, moduleRights)
    private val moduleTokens = normalize(moduleRights)
    private val funcTokens = normalize(funcConfig)

    /** 硬件/功能能力是否由云端明确给过；只有 rights 时不能推断“没有这个硬件”。 */
    val abilitiesKnown: Boolean
        get() = abilities.isNotEmpty() || funcConfig.isNotEmpty()

    /** 账号远程权限是否由云端明确给过；只有 abilities 时不能推断“账号无权限”。 */
    val rightsKnown: Boolean
        get() = rights.isNotEmpty() || moduleRights.isNotEmpty()

    /** 只要云端给过任意一组能力/权限，就可以用对应组做拒绝证据。 */
    val known: Boolean
        get() = abilitiesKnown || rightsKnown

    fun hasAbility(vararg aliases: String): Boolean = matches(abilityTokens, aliases)

    fun hasRight(vararg aliases: String): Boolean = matches(rightTokens, aliases)

    fun hasModuleRight(vararg aliases: String): Boolean = matches(moduleTokens, aliases)

    fun hasFuncConfig(vararg aliases: String): Boolean = matches(funcTokens, aliases)

    companion object {
        val UNKNOWN = VehicleCapabilities()

        /**
         * 只做“词元级”匹配，不做 `contains`：`seat_heat` 不能误命中 `seat_heater_boost`，
         * 但允许云端用 `vehicle.seat_heat`、`seat_heat:front` 这类带前缀/后缀的写法。
         */
        private fun matches(tokens: List<String>, aliases: Array<out String>): Boolean {
            if (tokens.isEmpty()) return false
            return aliases.any { alias ->
                val wanted = alias.trim().lowercase()
                wanted.isNotEmpty() && tokens.any { value ->
                    value == wanted ||
                        value.endsWith(".$wanted") ||
                        value.endsWith("_$wanted") ||
                        value.endsWith(":$wanted") ||
                        value.startsWith("$wanted.") ||
                        value.startsWith("${wanted}_") ||
                        value.startsWith("$wanted:")
                }
            }
        }

        private fun normalize(vararg groups: Set<String>): List<String> =
            groups.asSequence()
                .flatten()
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
                .toList()
    }
}
