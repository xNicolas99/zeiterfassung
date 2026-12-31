package io.github.xnicolas99.zeiterfassung

import androidx.work.BackoffPolicy
import androidx.work.NetworkType
import java.io.IOException
import java.net.UnknownHostException
import java.security.GeneralSecurityException
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupUploadTest {
    private fun after(error: Exception) = uploadState { throw error }

    @Test fun uploadIsRepeatedAfterNetworkAndServerFailures() {
        for (error in listOf(UnknownHostException(), IOException())) assertEquals(UploadState.RETRY, after(error))
        for (code in listOf(408, 423, 429, 500, 503, 507)) assertEquals("$code", UploadState.RETRY, after(UploadRejected(code)))
    }

    @Test fun uploadIsNotRepeatedWhenOnlyTheUserCanHelp() {
        for (code in listOf(301, 400, 401, 403, 404, 409)) assertEquals("$code", UploadState.FAILED, after(UploadRejected(code)))
        assertEquals(UploadState.FAILED, after(GeneralSecurityException()))
    }

    @Test fun uploadEndsOnceTheServerHasTheFile() {
        assertEquals(UploadState.DONE, uploadState { })
        // File names are unique. An existing one comes from an attempt whose answer was lost.
        assertEquals(UploadState.PRESENT, after(UploadRejected(412)))
    }

    @Test fun uploadWaitsForAConnectionAndKeepsItsFile() {
        val work = uploadRequest("WorkLog-1.wlb").workSpec
        assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
        assertEquals(BackoffPolicy.EXPONENTIAL, work.backoffPolicy)
        assertEquals("WorkLog-1.wlb", work.input.getString("name"))
    }
}
