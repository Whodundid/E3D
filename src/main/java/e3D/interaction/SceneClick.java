package e3D.interaction;

import java.awt.event.MouseEvent;

import e3D.entity.Entity;

/**
 * One Swing click against the displayed frame. The exact pixel owner and the
 * highest-order mesh intersection can differ. Either may be null on a miss.
 */
public record SceneClick(MouseEvent event, Entity picked, Ray ray, RayHit hit) {}

