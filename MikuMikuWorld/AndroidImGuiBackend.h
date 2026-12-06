#pragma once

#ifdef __ANDROID__
#include <android/input.h>
#endif

#if defined(__ANDROID__) || defined(MIKUMIKUWORLD_IOS)
namespace MikuMikuWorld
{
	void AndroidImGui_SetDisplay(int width, int height, float density);
    void AndroidImGui_SetSafeMargin(int x, int y);
	int AndroidImGui_GetViewportLeft();
	int AndroidImGui_GetViewportTop();
	int AndroidImGui_GetViewportWidth();
	int AndroidImGui_GetViewportHeight();
	void AndroidImGui_BeginFrame();
#ifdef __ANDROID__
	void AndroidImGui_HandleMotion(AInputEvent* event);
	void AndroidImGui_HandleKey(AInputEvent* event);
#endif
	void AndroidImGui_QueueText(const char* utf8);
	void AndroidImGui_QueueKey(int keyCode, bool down);
	float AndroidImGui_ConsumePinchZoom();
	// true while the current multi-finger gesture has spread far enough to be a zoom
	// (as opposed to two fingers gliding together, which scrolls)
	bool AndroidImGui_PinchSpread();
	// wheel ticks accumulated by a two/three-finger glide; consumed once per frame
	float AndroidImGui_ConsumeTouchScroll();
	// raw state of the current single-finger touch in ImGui coordinates:
	// false when no finger is down or during multi-touch gestures
	bool AndroidImGui_GetRawTouch(float* x, float* y);
        int AndroidImGui_ConsumeMultiTap();
        struct AndroidTouchDown { float x; float y; double ageSec; };
        int AndroidImGui_ConsumeTouchDowns(AndroidTouchDown* out, int maxCount);
        struct AndroidTouchEvent { int type; int id; float x; float y; double ageSec; };
        int AndroidImGui_ConsumeTouchEvents(AndroidTouchEvent* out, int maxCount);
	float AndroidImGui_GetDensity();
        extern bool gPlaytestTouchActive;
	void AndroidRequestExit();
	bool AndroidExitRequested();
}
#endif
