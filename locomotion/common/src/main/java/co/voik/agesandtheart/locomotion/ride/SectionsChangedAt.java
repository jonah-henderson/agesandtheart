package co.voik.agesandtheart.locomotion.ride;

/**
 * A chunk on the server telling when a block in each of its sections last changed, which a moving car asks before trusting
 * a stretch ahead it has already found clear. Given to {@code LevelChunk} by {@code LevelChunkChangesMixin}.
 */
public interface SectionsChangedAt {
    /** The game time a block in section [sectionIndex] last changed, or {@link Long#MIN_VALUE} where none has since it loaded. */
    long agesandtheart_locomotion$sectionChangedAt(int sectionIndex);
}
