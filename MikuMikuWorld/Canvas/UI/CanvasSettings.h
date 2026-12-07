#pragma once

namespace MikuMikuWorld
{
	// Settings > Canvas: intro, SEKAI Mode, chart checks, export and video options.
	void drawCanvasSettings();
	// Skills / FEVER / ALL PERFECT / score popup / effect sounds toggles and the MV lines and live
	// mode pickers, for the View menu and the preview's right-click menu.
	void drawPreviewEffectMenuItems();
	// The UI scale slider commits its value when released, not while dragged; call this
	// when the settings dialog opens to forget a drag that never finished.
	void cancelPendingUiScale();
}
