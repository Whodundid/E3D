package e3D.rendering.input;

import java.awt.Component;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.util.ArrayDeque;
import java.util.BitSet;

/** Optional polling adapter. Queued edges preserve a press/release that both happen between ticks. */
public class KeyInput implements KeyListener, FocusListener {

    //========
    // Fields
    //========

    private final BitSet down = new BitSet();
    private final BitSet pendingPressed = new BitSet();
    private final BitSet pendingReleased = new BitSet();
    private final BitSet pressed = new BitSet();
    private final BitSet released = new BitSet();
    private final ArrayDeque<Character> typed = new ArrayDeque<>();

    //===========
    // Overrides
    //===========

    @Override
    public synchronized void keyPressed(KeyEvent e) {
        int k = e.getKeyCode();

        if (k >= 0) {
            if (!down.get(k)) pendingPressed.set(k);

            down.set(k);
        }
    }

    @Override
    public synchronized void keyReleased(KeyEvent e) {
        int k = e.getKeyCode();

        if (k >= 0) {
            if (down.get(k)) pendingReleased.set(k);

            down.clear(k);
        }
    }

    @Override
    public synchronized void keyTyped(KeyEvent e) { typed.addLast(e.getKeyChar()); }

    @Override
    public void focusLost(FocusEvent e) { clear(); }

    @Override
    public void focusGained(FocusEvent e) {}

    //=========
    // Methods
    //=========

    public void attachTo(Component c) {
        c.setFocusable(true);
        c.addKeyListener(this);
        c.addFocusListener(this);
    }

    /**
     * Publishes the transitions accumulated since the previous tick. A quick tap
     * can appear in both sets even when the key is already up.
     */
    public synchronized void tick() {
        pressed.clear();
        pressed.or(pendingPressed);
        pendingPressed.clear();
        released.clear();
        released.or(pendingReleased);
        pendingReleased.clear();
    }

    public synchronized boolean isDown(int key) { return key >= 0 && down.get(key); }

    public synchronized boolean wasPressed(int key) { return key >= 0 && pressed.get(key); }

    public synchronized boolean wasReleased(int key) { return key >= 0 && released.get(key); }

    public synchronized Character pollTypedChar() { return typed.pollFirst(); }

    public synchronized void clear() {
        down.clear();
        pendingPressed.clear();
        pendingReleased.clear();
        pressed.clear();
        released.clear();
        typed.clear();
    }

}

