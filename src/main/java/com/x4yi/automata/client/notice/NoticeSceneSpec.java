package com.x4yi.automata.client.notice;

import net.minecraft.util.ResourceLocation;

public final class NoticeSceneSpec {

    public static final String OVERLAY_ID = "automata:dev_notice";

    public static final float RUN_IN_DURATION = 1.15F;
    public static final float PLACE_DURATION = 0.55F;
    public static final float BREAK_DURATION = 0.65F;
    public static final float RUN_OUT_DURATION = 1.05F;
    public static final float MAX_DT_SECONDS = 0.05F;
    public static final float BREAK_CRACK_END_RATIO = 0.55F;
    public static final float RUN_TILT_DEG = 10.0F;
    public static final float ACTOR_BASE_TILT_DEG = 6.0F;

    public static final int MARGIN_RIGHT = 8;
    public static final int MARGIN_BOTTOM = 16;
    public static final int BUTTON_HEIGHT = 18;
    public static final int BUTTON_GAP = 4;
    public static final int SIGN_GAP = 6;
    public static final int CENTER_MENU_HALF_WIDTH = 104;
    public static final int RIGHT_GUTTER_STACKED_MIN = 96;
    public static final int MIN_VIEWPORT_WIDTH = 423;
    public static final int MIN_VIEWPORT_HEIGHT = 166;
    public static final int MAX_SIGNS_TOTAL_WIDTH = 288;
    public static final int MIN_SIGNS_TOTAL_WIDTH = 120;
    public static final int MIN_HORIZONTAL_BUTTONS_WIDTH = 166;
    public static final float CLOSE_BUTTON_WIDTH_RATIO = 0.30F;
    public static final int MIN_CLOSE_BUTTON_WIDTH = 44;

    public static final float DEFAULT_ACTOR_SCALE = 26.0F;
    public static final float MIN_ACTOR_SCALE = 15.0F;
    public static final float GUTTER_TO_ACTOR_SCALE_DIVISOR = 9.0F;
    public static final float ACTOR_HALF_WIDTH_RATIO = 0.5F;
    public static final float ACTOR_HALF_WIDTH_PADDING = 3.0F;
    public static final float ACTOR_CLEARANCE_RATIO = 0.75F;
    public static final float ACTOR_CLEARANCE_PADDING = 4.0F;
    public static final float ENTRY_OFFSCREEN_MARGIN_RATIO = 1.4F;
    public static final float FAR_SCALE_RATIO = 0.75F;
    public static final int CLIP_FEET_PADDING = 8;
    public static final float LEFT_ACTOR_DEPTH_Z = 115.0F;
    public static final float RIGHT_ACTOR_DEPTH_Z = 128.0F;
    public static final float SIGN_DEPTH_Z = 190.0F;
    public static final float MODEL_UNIT = 0.0625F;
    public static final float SIGN_BOARD_WIDTH_UNITS = 1.5F;
    public static final float SIGN_BOARD_HALF_WIDTH = 0.75F;
    public static final float SIGN_BOARD_TOP_Y = -0.875F;
    public static final float SIGN_BOARD_BOTTOM_Y = -0.125F;
    public static final float SIGN_BOARD_FRONT_Z = -0.0635F;
    public static final float SIGN_STICK_LENGTH_UNITS = 0.875F;
    public static final float SIGN_YAW_HORIZONTAL = 2.5F;
    public static final float SIGN_YAW_STACKED = 1.5F;
    public static final float SIGN_PITCH_DEG = -1.5F;
    public static final float SIGN_BOARD_INNER_WIDTH = 1.40F;
    public static final float SIGN_BOARD_INNER_HEIGHT = 0.66F;
    public static final float SIGN_TEXT_UNIT_MAX = 0.0150F;
    public static final float SIGN_TEXT_UNIT_MIN = 0.0085F;
    public static final float SIGN_TEXT_UNIT_STEP = 0.0005F;
    public static final int SIGN_TEXT_MIN_WRAP_WIDTH = 40;
    public static final int SIGN_TEXT_LINE_GAP = 1;
    public static final int SIGN_TEXT_SECTION_GAP = 2;
    public static final float CRACK_ALPHA = 0.5F;
    public static final float CRACK_POLYGON_OFFSET = -3.0F;

    public static final int SIGN_TEXT_COLOR = 0xFF1A1008;
    public static final int SIGN_TITLE_COLOR = 0xFF3A1A04;
    public static final int[] WOOD_PARTICLE_COLORS = {
        0xFFB8945F, 0xFF9E7B48, 0xFF7F6034, 0xFFC8A670
    };

    public static final int DESTROY_STAGE_COUNT = 10;
    public static final ResourceLocation[] DESTROY_STAGE_TEXTURES = buildDestroyStageTextures();

    public static final ResourceLocation STEVE_SKIN = new ResourceLocation("textures/entity/steve.png");
    public static final ResourceLocation ALEX_SKIN = new ResourceLocation("textures/entity/alex.png");
    public static final ResourceLocation SIGN_TEXTURE = new ResourceLocation("textures/entity/sign.png");

    private NoticeSceneSpec() {}

    private static ResourceLocation[] buildDestroyStageTextures() {
        ResourceLocation[] out = new ResourceLocation[DESTROY_STAGE_COUNT];
        for (int i = 0; i < out.length; i++) {
            out[i] = new ResourceLocation("textures/blocks/destroy_stage_" + i + ".png");
        }
        return out;
    }
}
