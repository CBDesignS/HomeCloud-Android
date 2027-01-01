package com.cbdesigns.homecloud

import java.io.File
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CopiesTest {
    private val mobile = Destination("mobile","Mobile Files",bin=BinGrant(30,false))
    private fun row(name: String, bytes: Long = 12, dest: Destination = mobile) =
        CopyFile(dest,Entry(name,"image",bytes,1L,"version",name))

    @Test fun suggestionsAndGuards() {
        val a = row("original.jpg")
        val b = row("original (HomeCloud 0123456789abcdef).jpg")
        val c = row("other.jpg", dest=Destination("read","Protected"))
        assertEquals(listOf(c,a,b),suggested(listOf(b,a,c)))
        val group = CopyGroup(listOf(a,b))
        assertTrue(runCatching { cleanupPlan(listOf(group),setOf(a,b)) }.isFailure)
        assertTrue(runCatching { cleanupPlan(listOf(CopyGroup(listOf(a,c))),setOf(c)) }.isFailure)
        assertEquals(listOf(b to a),cleanupPlan(listOf(group),setOf(b)))
        assertEquals(0L,CopyGroup(listOf(c,c.copy(file=c.file.copy(name="third")))).savings)
        val many = (1..27).map { row("copy$it") }
        assertTrue(runCatching { cleanupPlan(listOf(CopyGroup(many)),many.take(26).toSet()) }.isFailure)
    }

    @Test fun prefilterAndMetadataReview() = runBlocking {
        val rows = (1..130).map { row("image$it.jpg") } +
            listOf(row("image1 (HomeCloud 0123456789abcdef).jpg", 11), row("empty",0),row("another",0))
        val sizes = mutableListOf<Int>()
        val report = compareFiles(rows,{ batch ->
            sizes.add(batch.size)
            batch.map { CopyHash("same",false) }
        }) { _,_ -> }
        assertEquals(listOf(64,64,2),sizes)
        assertEquals(130,report.compared)
        assertEquals(129*12L,report.exact.single().savings)
        assertEquals(2,report.variants.single().size)
    }

    @Test fun mobileFiles() = runBlocking {
        val fixture = System.getenv("HC_COPIES_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        require(server.getString("url").startsWith("https://127.0.0.1:"))
        val folder = destinations(server,true).single()
        require(folder.label == "Mobile Files")
        val client = LibraryClient(server)
        suspend fun scan(): CopyReport {
            val files = client.index(folder.id,"",currentCoroutineContext().job).files
            return compareFiles(files.map { CopyFile(folder,it) },client::compareCopies) { _,_ -> }
        }
        val first = scan()
        assertEquals(4,first.count)
        assertEquals(3,first.compared)
        assertEquals(16L,first.exact.single().savings)
        assertEquals(1,first.variants.size)
        assertEquals(3,scan().cached)
        val remove = first.exact.single().rows.single { it.file.name == "Copies/another.bin" }
        val (row,keep) = cleanupPlan(first.exact,setOf(remove)).single()
        client.recycleCopy(row,keep)
        assertEquals(0,scan().exact.size)
        assertEquals(BinTotal(1,16),destinations(server,true).single().totals)
    }
}
