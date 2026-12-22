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
    private val dwell = GeofencingRequest.INITIAL_TRIGGER_DWELL
    private fun place(seq: Long) = Entry(seq, "p$seq", "PLACE", 1, "UTC", 1, "Test", "", false,
        """{"name":"Test","lat":0,"lon":0,"radius":125}""", "", "", 1, 2)
    private fun signal(seq: Long, event: String, id: String, at: Long) =
        Entry(seq, "g$seq", "GEO", at, "UTC", at, "Geofence", "", false,
            """{"placeId":"$id","event":"$event","received":$at}""", "", "", at, 2)

    @Test fun onlyUninterruptedOpenVisitsSuppressInitialDwellAndBothRetainFutureTransitions() {
        val places = listOf(place(1), place(2))
        val first = planFences(places, emptySet(), null, 2, 0, now = 88_000_000)
        assertEquals(dwell, first.requests().single().initialTrigger)
        val noVisit = planFences(places, first.ids, first.markers, 2, 0, now = 88_000_000)
        assertEquals(dwell, noVisit.requests().single().initialTrigger)
        val rows = places + signal(3, "ENTER", "p2", 1000) + signal(4, "EXIT", "p2", 2000) +
            signal(5, "ENTER", "p1", 86_400_000)
        val mixed = planFences(rows, first.ids, first.markers, 2, 0, now = 88_000_000)
        val requests = mixed.requests()
        assertEquals(2, requests.size)
        val triggers = requests.associate { request ->
            val fence = request.geofences.single()
            assertEquals(Geofence.GEOFENCE_TRANSITION_DWELL or Geofence.GEOFENCE_TRANSITION_EXIT,
                fence.transitionTypes)
            assertEquals(120_000, fence.loiteringDelay)
            fence.requestId to request.initialTrigger
        }
        assertEquals(mapOf("p1" to 0, "p2" to dwell), triggers)
        val bothOpen = rows + signal(6, "ENTER", "p2", 86_500_000)
        val reopened = planFences(bothOpen, mixed.ids, mixed.markers, 2, 0, now = 88_000_000)
        assertEquals(0, reopened.requests().single().initialTrigger)
        assertEquals(dwell, planFences(bothOpen, mixed.ids, mixed.markers, 3, 0, now = 88_000_000).requests().single().initialTrigger)
        assertEquals(dwell, planFences(bothOpen, mixed.ids, mixed.markers, 2, 87_000_000, now = 88_000_000).requests().single().initialTrigger)
    }

    @Test fun upgradeFromIdsOnlyPreservesDwellUntilAnOpenVisitIsKnown() {
        val ids = setOf("p1")
        val rows = listOf(place(1), signal(2, "ENTER", "p1", 1000))
        assertEquals(0, planFences(rows, ids, null, 2, 0, now = 3000).requests().single().initialTrigger)
        val closed = rows + signal(3, "EXIT", "p1", 2000)
        assertEquals(dwell, planFences(closed, ids, null, 2, 0, now = 3000).requests().single().initialTrigger)
        assertEquals(dwell, planFences(rows, ids, null, 2, 1500, now = 3000).requests().single().initialTrigger)
    }
}
