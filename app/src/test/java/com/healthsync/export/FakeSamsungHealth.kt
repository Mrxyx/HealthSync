package com.healthsync.export

import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.android.sdk.health.data.data.AggregatedData
import com.samsung.android.sdk.health.data.data.Change
import com.samsung.android.sdk.health.data.data.ChangeType
import com.samsung.android.sdk.health.data.data.DataPoint
import com.samsung.android.sdk.health.data.data.HealthDataPoint
import com.samsung.android.sdk.health.data.request.ChangedDataRequest
import com.samsung.android.sdk.health.data.request.DataType
import com.samsung.android.sdk.health.data.request.ReadDataRequest
import com.samsung.android.sdk.health.data.response.DataResponse
import java.lang.reflect.Proxy
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Answers the Samsung Health calls the app makes. The SDK has no test support, so its
 * private constructors are opened by reflection.
 */
class FakeSamsungHealth {
    /** Entries by Samsung type name. */
    val entries = mutableMapOf<String, MutableList<HealthDataPoint>>()
    val changes = mutableMapOf<String, List<Change<DataPoint>>>()
    val steps = mutableMapOf<LocalDate, Long>()

    /** The calls the app made, in order. */
    val calls = mutableListOf<String>()

    /** Fails the read of this type once, as if Android had stopped the app. */
    var failOnce: String? = null

    val store: HealthDataStore = Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(HealthDataStore::class.java)
    ) { _, method, args ->
        calls += method.name
        when (method.name) {
            "getGrantedPermissions" -> args[0]
            "readData" -> {
                val type = typeOf(args[0] as ReadDataRequest<*>)
                if (failOnce == type) {
                    failOnce = null
                    error("interrupted")
                }
                response(entries[type].orEmpty())
            }
            "readChanges" -> response(changes[typeOf(args[0] as ChangedDataRequest<*>)].orEmpty())
            "aggregateData" -> response(stepTotals())
            else -> error("Not faked: ${method.name}")
        }
    } as HealthDataStore

    private fun stepTotals(): List<AggregatedData<Long>> {
        val constructor = AggregatedData::class.java.getDeclaredConstructor(
            Any::class.java, Instant::class.java, Instant::class.java
        ).apply { isAccessible = true }
        val zone = ZoneId.systemDefault()
        return steps.map { (day, count) ->
            @Suppress("UNCHECKED_CAST")
            constructor.newInstance(
                count, day.atStartOfDay(zone).toInstant(), day.plusDays(1).atStartOfDay(zone).toInstant()
            ) as AggregatedData<Long>
        }
    }

    private fun typeOf(request: Any): String {
        val type = generateSequence<Class<*>>(request.javaClass) { it.superclass }
            .flatMap { it.declaredFields.asSequence() }
            .first { DataType::class.java.isAssignableFrom(it.type) }
        type.isAccessible = true
        return (type.get(request) as DataType).name
    }

    private fun response(items: List<Any>): Any =
        DataResponse::class.java.getDeclaredConstructor(String::class.java, ArrayList::class.java)
            .apply { isAccessible = true }
            .newInstance(null, ArrayList(items))

    companion object {
        fun withUid(point: HealthDataPoint, uid: String): HealthDataPoint {
            // The builder is meant for writing and leaves out the id that Samsung assigns.
            val empty = HealthDataPoint::class.java.declaredFields
                .filter { it.type == String::class.java }
                .onEach { it.isAccessible = true }
            for (field in empty) {
                val before = field.get(point)
                field.set(point, uid)
                if (runCatching { point.uid }.getOrNull() == uid) return point
                field.set(point, before)
            }
            error("No id field")
        }

        fun change(type: ChangeType, point: HealthDataPoint?, deletedUid: String?): Change<DataPoint> {
            val constructor = Change::class.java.getDeclaredConstructor(
                ChangeType::class.java, Instant::class.java, DataPoint::class.java, String::class.java
            ).apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            return constructor.newInstance(type, Instant.now(), point, deletedUid) as Change<DataPoint>
        }
    }
}
