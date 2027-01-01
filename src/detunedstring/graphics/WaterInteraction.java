package detunedstring.graphics;

/**
 * Client water contact for this frame. Subscribe with Events.on(WaterInteraction.class, ...).
 * Submit while in contact, then stop. The wave field carries the released water away.
 * Never retain this object. Only submit sources the current viewer is allowed to see.
 */
public interface WaterInteraction {
    /** Units may implement this directly. Other objects may use the frame event. */
    interface Source {
        void contact(WaterInteraction water);
    }

    /** Game ticks since this world/viewer was selected. Pauses with the game. */
    float time();

    /** World coordinates and radius. Positive pressure depresses water, negative lifts it.
     * Strength is clamped to [-1, 1]. Do not multiply it by frame delta. */
    void pressure(float x, float y, float radius, float strength);
}
