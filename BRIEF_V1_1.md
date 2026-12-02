# Brief v1.1: responsive text size (follow widget size)

## Context
v1.0 built and working on Rita's Galaxy S25 via LockStar. Rita resizes the widget freely in LockStar; currently text stays 14sp/36sp fixed, leaving dead space in a large widget. Make text scale to fill whatever size the host gives the widget.

## Change (only this)
- In TimeLostWidgetProvider, override onAppWidgetOptionsChanged and also apply sizing in the normal update path (onUpdate / refresh broadcast), reading size from AppWidgetManager.getAppWidgetOptions(appWidgetId):
  - Prefer OPTION_APPWIDGET_SIZES (API 31+): list of SizeF in dp. If multiple entries, use the one with the largest area that is non-zero.
  - Fallback: OPTION_APPWIDGET_MIN_WIDTH / OPTION_APPWIDGET_MIN_HEIGHT (dp).
  - If no size available (0), keep v1.0 defaults (14sp / 36sp).
- Compute text sizes from widget height H and width W (dp):
  - line2Sp = clamp( min(H * 0.34, W * 0.20), 24f, 84f )
  - line1Sp = clamp( line2Sp * 0.38f, 11f, 30f )
  - Sanity anchors: at v1.0 default ~154x68dp -> line2 ≈ 30-36sp range acceptable; at 300x150dp -> line2 ≈ 51sp; at 400x220dp -> line2 ≈ 75sp.
- Apply with RemoteViews.setTextViewTextSize(viewId, TypedValue.COMPLEX_UNIT_SP, size) for both lines on every update (RemoteViews is rebuilt each update anyway).
- Keep everything else identical: texts, white, bold line2, transparent, tap behaviour, data source, format.

## Version / deliverables
- versionCode 2, versionName "1.1"
- Do NOT try to run gradle yourself (your session's Bash is blocked for it; Rei runs the build). Just edit code + bump version, and report which files changed and the exact formula implemented.
