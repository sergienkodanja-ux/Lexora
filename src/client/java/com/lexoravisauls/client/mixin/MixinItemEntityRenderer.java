package com.lexoravisauls.client.mixin;

import com.lexoravisauls.client.core.ClientData;
import com.lexoravisauls.client.gui.LexoraGui;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.ItemEntityRenderer;
import net.minecraft.client.render.entity.state.ItemEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.ItemEntity;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.WeakHashMap;

@Mixin(ItemEntityRenderer.class)
public class MixinItemEntityRenderer {

    @Unique
    private static final WeakHashMap<ItemEntityRenderState, Boolean> lexora$groundStateMap = new WeakHashMap<>();
    @Unique
    private static final HashMap<Integer, Integer> lexora$groundHoldMap = new HashMap<>();

    @Inject(method = "updateRenderState(Lnet/minecraft/entity/ItemEntity;Lnet/minecraft/client/render/entity/state/ItemEntityRenderState;F)V", at = @At("HEAD"))
    private void captureGroundState(ItemEntity entity, ItemEntityRenderState state, float tickDelta, CallbackInfo ci) {
        boolean enabled = isItemPhysicsEnabled();
        if (enabled) {
            boolean ground = resolveGroundState(entity, entity.isOnGround());
            lexora$groundStateMap.put(state, ground);
        }
    }

    @Inject(method = "render(Lnet/minecraft/client/render/entity/state/ItemEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/util/math/MatrixStack;multiply(Lorg/joml/Quaternionf;)V", shift = At.Shift.AFTER))
    private void makeItemsPhysic(ItemEntityRenderState state, MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, CallbackInfo ci) {
        if (!isItemPhysicsEnabled()) return;

        matrices.pop(); // Сбрасываем ванильное смещение и вращение
        matrices.push();

        boolean onGround = lexora$groundStateMap.getOrDefault(state, false);
        float scale = getItemScale();
        float speed = getItemSpinSpeed();

        if (onGround) {
            // Лежит плашмя на земле под индивидуальным случайным углом на основе seed
            float randomYaw = (state.seed * 13.5f) % 360.0f;
            matrices.translate(0.0, 0.0625, 0.0);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(randomYaw));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0f));
        } else {
            // В воздухе: реалистичное 3D вращение (кувыркание) во всех плоскостях
            matrices.translate(0.0, 0.2, 0.0);
            float age = state.age;
            float offset = state.uniqueOffset;
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((age * 20.0f * speed + offset * 360.0f) % 360.0f));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees((age * 25.0f * speed + offset * 180.0f) % 360.0f));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((age * 15.0f * speed + offset * 90.0f) % 360.0f));
        }

        if (Math.abs(scale - 1.0f) > 0.001f) {
            matrices.scale(scale, scale, scale);
        }
    }

    @Unique
    private static boolean isItemPhysicsEnabled() {
        return ClientData.moduleStates.getOrDefault("Item Physics",
                LexoraGui.moduleStates.getOrDefault("Item Physics", false));
    }

    @Unique
    private static float getItemScale() {
        return ClientData.numSettings.getOrDefault("Item Scale",
                LexoraGui.numSettings.getOrDefault("Item Scale", 1.0f));
    }

    @Unique
    private static float getItemSpinSpeed() {
        return ClientData.numSettings.getOrDefault("Item Spin Speed",
                LexoraGui.numSettings.getOrDefault("Item Spin Speed", 1.0f));
    }

    @Unique
    private static boolean resolveGroundState(ItemEntity entity, boolean onGround) {
        int entityId = entity.getId();
        if (onGround) {
            lexora$groundHoldMap.put(entityId, 8);
            trimGroundMap();
            return true;
        }
        Integer holdTicks = lexora$groundHoldMap.get(entityId);
        if (holdTicks == null || holdTicks <= 0) {
            return false;
        }
        Vec3d velocity = entity.getVelocity();
        boolean lowMotion = Math.abs(velocity.x) <= 0.08 && Math.abs(velocity.y) <= 0.08 && Math.abs(velocity.z) <= 0.08;
        if (!lowMotion) {
            lexora$groundHoldMap.remove(entityId);
            return false;
        }
        if (holdTicks == 1) {
            lexora$groundHoldMap.remove(entityId);
        } else {
            lexora$groundHoldMap.put(entityId, holdTicks - 1);
        }
        return true;
    }

    @Unique
    private static void trimGroundMap() {
        if (lexora$groundHoldMap.size() > 4096) {
            lexora$groundHoldMap.clear();
        }
    }
}