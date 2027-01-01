/*
 * Copyright (C) 2026 The Loxy OS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.internal.loxy;

/**
 * The one table of sizes (item 340.1), between the iPhone's and One UI's; LoxyCommon's LoxyDesign and the text
 * dimens in dimens_material.xml carry the same numbers. Six text sizes, no others:
 *
 * <pre>
 *   34 page title · 20 title · 17 row and button · 15 running text, small control · 14 second line · 12 label
 * </pre>
 *
 * What stands around a text follows from it: a symbol is about 1.5 × its text, a control about 3 × its text.
 *
 * @hide
 */
public final class LoxySizes {
    /** sp */
    public static final float PAGE_TITLE = 34f;
    public static final float TITLE = 20f;
    public static final float ROW = 17f;
    public static final float BODY = 15f;
    public static final float SECOND = 14f;
    public static final float LABEL = 12f;

    /** dp */
    public static final float BUTTON = 52f;
    public static final float BUTTON_SMALL = 40f;
    /** The round button of a page's header (back, close, more), as large as Apple's (357). */
    public static final float BUTTON_ROUND = 44f;
    public static final float ROW_ONE = 58f;
    public static final float ROW_TWO = 72f;
    public static final float SYMBOL_ROW = 26f;
    public static final float SYMBOL_BUTTON = 24f;
    public static final float SYMBOL_SMALL = 20f;
    public static final float PAD = 20f;
    public static final float GAP = 14f;

    private LoxySizes() {
    }
}
