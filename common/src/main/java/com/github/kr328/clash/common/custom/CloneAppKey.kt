package com.github.kr328.clash.common.custom

// CUSTOM: 访问控制应用列表的分身应用键（纯逻辑，无 Android 依赖）
object CloneAppKey {
    /** 本空间应用用原包名；其他使用者空间（分身）用 "包名:使用者ID"。 */
    fun make(packageName: String, userId: Int, selfUserId: Int): String =
        if (userId == selfUserId) packageName else "$packageName:$userId"

    fun packageOf(key: String): String = key.substringBefore(':')

    fun userIdOf(key: String, selfUserId: Int): Int =
        key.substringAfter(':', "").toIntOrNull() ?: selfUserId

    /** 把已选键还原成交给 VpnService 的包名集合。 */
    fun packages(keys: Collection<String>): Set<String> =
        keys.mapTo(LinkedHashSet()) { packageOf(it) }
}
