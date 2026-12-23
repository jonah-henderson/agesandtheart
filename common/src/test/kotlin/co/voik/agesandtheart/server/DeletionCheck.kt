package co.voik.agesandtheart.server

import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * Whether deleting an Age really deletes it (design §7.8's `/age delete`, and `Ages.delete`).
 *
 * **The regression this exists for is a delete that only forgets.** Dropping the recipe and taking the level
 * out of the server is the visible half, and an Age that has gone from `/age list` looks deleted from every
 * angle a player has — while its region files sit on disk forever, and the *next* Age of that name opens on
 * top of them. So the assertions here are about the folder rather than about the listing.
 *
 * It also guards the order that makes that possible: region files are held open by a running level, so a
 * delete that unlinks before closing succeeds and leaves the directory behind.
 */
@Tags(NEEDS_SERVER)
class DeletionCheck : FunSpec({
    val server = DrivenServer.shared

    /** Writes [age] and generates one chunk of it, which the server holds in memory until the level saves. */
    fun writtenAndVisited(age: String) {
        server.run("age write $age age gentle landmass")
        server.run("execute in agesandtheart:$age run forceload add 0 0")
    }

    test("a deleted Age takes its saved chunks with it, and leaves its name free for a new world") {
        writtenAndVisited("gone")
        // An Age with nothing on disk proves nothing about deleting one that has.
        server.run("save-all flush")
        val saved = server.savedChunksOf("gone")
        check(server.regionFilesOf("gone").isNotEmpty()) {
            "expected generated chunks at ${saved.path}, so this check cannot see what it guards"
        }

        server.run("age delete gone")
        check(!saved.exists()) { "'/age delete' left ${saved.path} behind" }
        check(!server.run("age list").contains("gone")) { "a deleted Age is still listed" }

        // The same name, written again, is not quietly the old Age: nothing of it was left to open on top of.
        val written = server.run("age write gone age pillared landmass")
        check(written.contains("gone")) { "the name did not come free after deletion:\n$written" }
        check(server.run("age list").contains("gone")) { "the rewritten Age is not listed" }
        server.run("age delete gone")
    }

    test("a renamed Age takes its saved chunks with it and leaves nothing behind") {
        // The crystal viewer's preview, renamed after its book's title as the book takes it over.
        writtenAndVisited("age_preview")
        val before = server.savedChunksOf("age_preview")

        val renamed = server.run("age rename age_preview titled")
        check(renamed.contains("Renamed")) { "the rename was refused:\n$renamed" }

        // Region files under the new id are what the rename's save-then-move puts there, and all a reopened Age reads.
        val after = server.savedChunksOf("titled")
        check(!before.exists()) { "'/age rename' left ${before.path} behind" }
        check(server.regionFilesOf("titled").isNotEmpty()) { "the renamed Age has no region files at ${after.path}: its chunks were lost" }
        val listed = server.run("age list")
        check(listed.contains("titled") && !listed.contains("age_preview")) { "the listing did not follow the rename:\n$listed" }
        server.run("age delete titled")
    }

    test("a rename onto a taken name is refused and moves nothing") {
        server.run("age write kept_a age gentle landmass")
        server.run("age write kept_b age gentle landmass")
        val refused = server.run("age rename kept_a kept_b")
        check(refused.contains("Could not rename")) { "a rename onto an existing Age went through:\n$refused" }
        val listed = server.run("age list")
        check(listed.contains("kept_a") && listed.contains("kept_b")) { "a refused rename lost an Age:\n$listed" }
        server.run("age delete kept_a")
        server.run("age delete kept_b")
    }
})

/** The files an Age's generated chunks are saved in. */
private fun DrivenServer.regionFilesOf(age: String) =
    savedChunksOf(age).resolve("region").listFiles { file -> file.name.endsWith(".mca") }.orEmpty().toList()
