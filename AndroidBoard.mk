LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)

# include the non-open-source counterpart to this file
-include vendor/lge/e400/AndroidBoardVendor.mk

# No live wallpapers: they keep the CPU and GPU busy. common_full.mk adds them
# to PRODUCT_PACKAGES, so drop them through the package override list, hooked
# on a module this device always installs.
PACKAGES.audio_policy.msm7x27a.OVERRIDES := Galaxy4 HoloSpiralWallpaper \
    LiveWallpapers MagicSmokeWallpapers NoiseField PhaseBeam \
    VisualizationWallpapers
