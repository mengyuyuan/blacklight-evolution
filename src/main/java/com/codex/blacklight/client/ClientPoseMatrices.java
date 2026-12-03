package com.codex.blacklight.client;

import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

public final class ClientPoseMatrices {
    private ClientPoseMatrices() {}
    public static void multiply(PoseStack stack, Matrix4f matrix) {
        stack.mulPoseMatrix(matrix);
        Matrix3f normal = new Matrix3f(matrix);
        if (Math.abs(normal.determinant()) > 1e-6F) {
            stack.last().normal().mul(normal.invert().transpose());
        }
    }
}
