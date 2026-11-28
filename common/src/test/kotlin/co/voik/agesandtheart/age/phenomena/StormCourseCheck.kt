package co.voik.agesandtheart.age.phenomena

import io.kotest.core.spec.style.FunSpec
import io.netty.buffer.Unpooled

/**
 * A storm's course as a client far from it is told it ([StormSightings]): the same course, and so the same lights,
 * as the storm itself would give, and kept on the list until its last light has gone out.
 */
class StormCourseCheck : FunSpec({

    test("a course comes through the payload unchanged, with the same flight for every body") {
        for (sent in COURSES) {
            val buffer = Unpooled.buffer()
            StormCourse.STREAM_CODEC.encode(buffer, sent)
            val received = StormCourse.STREAM_CODEC.decode(buffer)
            check(received == sent) { "sent $sent and received $received" }
            for (number in 0..<sent.bodies) {
                check(received.flightOf(number) == sent.flightOf(number)) { "body $number of ${sent.identity} flies differently once sent" }
            }
        }
    }

    test("a course stays on the list until its last body has fallen") {
        for (course in COURSES) {
            val lastFall = (0..<course.bodies).maxOf { course.gatheredAt + course.flightOf(it).fallsAt }
            check(course.lastFallsAt >= lastFall) {
                "storm ${course.identity} drops off at ${course.lastFallsAt} with a body still to fall at $lastFall"
            }
        }
    }
}) {
    private companion object {
        val COURSES = listOf(
            StormCourse(1L, 10.5, 70.0, -3.5, 1000L, 60, 300, 0.4f, 64f, 1.0f, null, null, 1.0f, false),
            StormCourse(-77L, 0.0, 120.0, 0.0, 0L, 1, 1, 0.2f, 3f, 2.0f, "red", 200, 2.7f, true),
            StormCourse(90210L, -400.25, 64.0, 812.75, 123456L, 240, 1200, 0.7f, 135f, 0.5f, "cyan", null, 1.0f, false),
            StormCourse(
                5L, 3.5, 90.0, 7.5, 2000L, 1, 1, 0.3f, 3f, 1.0f, null, null, 1.8f, true,
                bearing = 2.1f, ringPath = RingPath(SkyDirection(2.0f, 0.45f), SkyDirection(2.1f, 0.3f)),
            ),
        )
    }
}
