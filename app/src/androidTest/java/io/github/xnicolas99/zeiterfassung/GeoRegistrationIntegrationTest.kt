package io.github.xnicolas99.zeiterfassung

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Build the real SDK requests without registering a region or asking for location permission. */
@RunWith(AndroidJUnit4::class)
class GeoRegistrationIntegrationTest {
    @Test fun onlyNewRegionsRequestInitialDwellAndBothRetainFutureTransitions() {
        fun place(seq: Long) = Entry(seq, "p$seq", "PLACE", 1, "UTC", 1, "Test", "", false,
            """{"name":"Test","lat":0,"lon":0,"radius":125}""", "", "", 1, 2)
        val first = planFences(listOf(place(1)), emptySet(), null, 2, 0)
        assertEquals(GeofencingRequest.INITIAL_TRIGGER_DWELL, first.requests().single().initialTrigger)
        val mixed = planFences(listOf(place(1), place(2)), first.ids, first.markers, 2, 0)
        val requests = mixed.requests()
        assertEquals(2, requests.size)
        val triggers = requests.associate { request ->
            val fence = request.geofences.single()
            assertEquals(Geofence.GEOFENCE_TRANSITION_DWELL or Geofence.GEOFENCE_TRANSITION_EXIT,
                fence.transitionTypes)
            assertEquals(120_000, fence.loiteringDelay)
            fence.requestId to request.initialTrigger
        }
        assertEquals(mapOf("p1" to 0, "p2" to GeofencingRequest.INITIAL_TRIGGER_DWELL), triggers)
        val reopened = planFences(listOf(place(1), place(2)), mixed.ids, mixed.markers, 2, 0)
        assertEquals(0, reopened.requests().single().initialTrigger)
    }
}
