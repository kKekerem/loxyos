/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.common;

/**
 * Item 317.12: how the home screen arrives while the lock screen gives way (loxy_unlock_anim). The launcher moves its
 * icons by these numbers and the choice page draws with them.
 */
public final class LoxyUnlockMotion {
    /** The icons wait until most of the lock screen has left their place. */
    public static final float WAIT_S = 0.16f;
    /** The dock follows the page. */
    public static final float DOCK_S = 0.04f;
    /** "zoom": how much nearer the icons start; "slide": how far below their place (dp). */
    public static final float ZOOM = 1.14f;
    public static final float SLIDE_DP = 44f;
    /** Stiffness, damping ratio. */
    public static final float[] MOVE = {240f, 0.86f};
    public static final float[] APPEAR = {150f, 1f};

    private LoxyUnlockMotion() {}
}
