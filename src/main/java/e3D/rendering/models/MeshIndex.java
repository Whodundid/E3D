package e3D.rendering.models;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import e3D.math.Matrix4;
import e3D.math.Vector3;

/** Immutable local-space hierarchy. Queries return conservative candidates in original face order. */
public final class MeshIndex {

    //===============
    // Static Fields
    //===============

    private static final int LEAF_SIZE = 24;
    private static final int MAX_DEPTH = 20;

    //==============================
    // Static Classes/Enums/Records
    //==============================

    public enum Type {
        BVH,
        OCTREE

        ;

    }

    private record Node(MeshBounds bounds, int from, int to, Node[] children) {}

    private record Cell(double x, double y, double z, double size) {

        //=========
        // Methods
        //=========

        int octant(Triangle face) {
            int index = 0;
            if (center(face, 0) >= x) index |= 1;
            if (center(face, 1) >= y) index |= 2;
            if (center(face, 2) >= z) index |= 4;

            return index;
        }

        Cell child(int index) {
            double offset = size * .25;
            double horizontal = ((index & 1) == 0) ? -offset : offset;
            double vertical = ((index & 2) == 0) ? -offset : offset;
            double depth = ((index & 4) == 0) ? -offset : offset;

            return new Cell(x + horizontal, y + vertical, z + depth, size * .5);
        }

    }

    //========
    // Fields
    //========

    private final Type type;
    private final Node root;
    private final int[] faces;

    //==============
    // Constructors
    //==============

    MeshIndex(List<Triangle> triangles, Type type, MeshBounds bounds) {
        this.type = Objects.requireNonNull(type);
        Integer[] order = new Integer[triangles.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;

        var cell = new Cell(bounds.center(0), bounds.center(1), bounds.center(2), bounds.extent());
        root = build(triangles, order, 0, order.length, cell, 0);

        faces = new int[order.length];
        for (int i = 0; i < order.length; i++) faces[i] = order[i];
    }

    //=========
    // Methods
    //=========

    public void selectVisible(Matrix4 transform, BitSet result) {
        result.clear();
        visit(root, transform, null, null, result);
    }

    public void selectRay(Vector3 origin, Vector3 direction, BitSet result) {
        result.clear();
        visit(root, null, origin, direction, result);
    }

    //==================
    // Internal Methods
    //==================

    private Node build(
        List<Triangle> triangles,
        Integer[] order,
        int from,
        int to,
        Cell cell,
        int depth
    ){
        // entire triangles determine rejection bounds, even across octant boundaries
        var bounds = new MeshBounds(triangles, order, from, to);
        if (to - from <= LEAF_SIZE || depth >= MAX_DEPTH || cell.size == 0) {
            return new Node(bounds, from, to, null);
        }

        if (type == Type.BVH) {
            int axis = bounds.longestAxis();
            Comparator<Integer> compare = Comparator.comparingDouble(i -> center(triangles.get(i), axis));
            Arrays.sort(order, from, to, compare);

            int middle = from + (to - from) / 2;
            Node left = build(triangles, order, from, middle, cell, depth + 1);
            Node right = build(triangles, order, middle, to, cell, depth + 1);
            return new Node(bounds, from, to, new Node[] { left, right });
        }

        Comparator<Integer> compare = Comparator.comparingInt(i -> cell.octant(triangles.get(i)));
        Arrays.sort(order, from, to, compare);
        List<Node> children = new ArrayList<>(8);
        int start = from;

        while (start < to) {
            int octant = cell.octant(triangles.get(order[start]));
            int end = start + 1;
            while (end < to && cell.octant(triangles.get(order[end])) == octant) end++;

            Cell child = cell.child(octant);
            children.add(build(triangles, order, start, end, child, depth + 1));
            start = end;
        }

        return new Node(bounds, from, to, children.toArray(Node[]::new));
    }

    private void visit(Node node, Matrix4 transform, Vector3 origin, Vector3 direction, BitSet result) {
        boolean outside = (transform != null)
            ? node.bounds.outside(transform)
            : !node.bounds.intersects(origin, direction)
        ;
        if (outside) return;

        if (node.children == null) {
            for (int i = node.from; i < node.to; i++) result.set(faces[i]);
            return;
        }

        for (Node child : node.children) visit(child, transform, origin, direction, result);
    }

    //=========
    // Getters
    //=========

    public Type getType() { return type; }

    //=======================
    // Static Helper Methods
    //=======================

    private static double center(Triangle face, int axis) {
        Vector3 first = face.v0.pos;
        Vector3 second = face.v1.pos;
        Vector3 third = face.v2.pos;

        return switch (axis) {
            case 0 -> ((double) first.x + second.x + third.x) / 3;
            case 1 -> ((double) first.y + second.y + third.y) / 3;
            default -> ((double) first.z + second.z + third.z) / 3;
        };
    }

}

