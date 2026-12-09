package androidx.compose.material.icons.filled

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.ui.graphics.vector.ImageVector

private var _chatBubble: ImageVector? = null

val Icons.Filled.ChatBubble: ImageVector
  get() {
    if (_chatBubble != null) return _chatBubble!!
    _chatBubble = materialIcon(name = "Filled.ChatBubble") {
      materialPath {
        moveTo(20.0f, 2.0f)
        horizontalLineTo(4.0f)
        curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
        verticalLineToRelative(18.0f)
        lineToRelative(4.0f, -4.0f)
        horizontalLineToRelative(14.0f)
        curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
        verticalLineTo(4.0f)
        curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
        close()
      }
    }
    return _chatBubble!!
  }

private var _code: ImageVector? = null

val Icons.Filled.Code: ImageVector
  get() {
    if (_code != null) return _code!!
    _code = materialIcon(name = "Filled.Code") {
      materialPath {
        moveTo(9.4f, 16.6f)
        lineTo(4.8f, 12.0f)
        lineToRelative(4.6f, -4.6f)
        lineTo(8.0f, 6.0f)
        lineToRelative(-6.0f, 6.0f)
        lineToRelative(6.0f, 6.0f)
        lineToRelative(1.4f, -1.4f)
        close()
        moveTo(14.6f, 16.6f)
        lineToRelative(4.6f, -4.6f)
        lineToRelative(-4.6f, -4.6f)
        lineTo(16.0f, 6.0f)
        lineToRelative(6.0f, 6.0f)
        lineToRelative(-6.0f, 6.0f)
        lineToRelative(-1.4f, -1.4f)
        close()
      }
    }
    return _code!!
  }

private var _description: ImageVector? = null

val Icons.Filled.Description: ImageVector
  get() {
    if (_description != null) return _description!!
    _description = materialIcon(name = "Filled.Description") {
      materialPath {
        moveTo(14.0f, 2.0f)
        lineTo(6.0f, 2.0f)
        curveToRelative(-1.1f, 0.0f, -1.99f, 0.9f, -1.99f, 2.0f)
        lineTo(4.0f, 20.0f)
        curveToRelative(0.0f, 1.1f, 0.89f, 2.0f, 1.99f, 2.0f)
        lineTo(18.0f, 22.0f)
        curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
        lineTo(20.0f, 8.0f)
        lineToRelative(-6.0f, -6.0f)
        close()
        moveTo(16.0f, 18.0f)
        lineTo(8.0f, 18.0f)
        verticalLineToRelative(-2.0f)
        horizontalLineToRelative(8.0f)
        verticalLineToRelative(2.0f)
        close()
        moveTo(16.0f, 14.0f)
        lineTo(8.0f, 14.0f)
        verticalLineToRelative(-2.0f)
        horizontalLineToRelative(8.0f)
        verticalLineToRelative(2.0f)
        close()
        moveTo(13.0f, 9.0f)
        lineTo(13.0f, 3.5f)
        lineTo(18.5f, 9.0f)
        lineTo(13.0f, 9.0f)
        close()
      }
    }
    return _description!!
  }

private var _folder: ImageVector? = null

val Icons.Filled.Folder: ImageVector
  get() {
    if (_folder != null) return _folder!!
    _folder = materialIcon(name = "Filled.Folder") {
      materialPath {
        moveTo(10.0f, 4.0f)
        horizontalLineTo(4.0f)
        curveToRelative(-1.1f, 0.0f, -1.99f, 0.9f, -1.99f, 2.0f)
        lineTo(2.0f, 18.0f)
        curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
        horizontalLineToRelative(16.0f)
        curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
        verticalLineTo(8.0f)
        curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
        horizontalLineToRelative(-8.0f)
        lineToRelative(-2.0f, -2.0f)
        close()
      }
    }
    return _folder!!
  }

private var _language: ImageVector? = null

val Icons.Filled.Language: ImageVector
  get() {
    if (_language != null) return _language!!
    _language = materialIcon(name = "Filled.Language") {
      materialPath {
        moveTo(11.99f, 2.0f)
        curveTo(6.47f, 2.0f, 2.0f, 6.48f, 2.0f, 12.0f)
        reflectiveCurveToRelative(4.47f, 10.0f, 9.99f, 10.0f)
        curveTo(17.52f, 22.0f, 22.0f, 17.52f, 22.0f, 12.0f)
        reflectiveCurveTo(17.52f, 2.0f, 11.99f, 2.0f)
        close()
        moveTo(18.92f, 8.0f)
        horizontalLineToRelative(-2.95f)
        curveToRelative(-0.32f, -1.25f, -0.78f, -2.45f, -1.38f, -3.56f)
        curveToRelative(1.84f, 0.63f, 3.37f, 1.91f, 4.33f, 3.56f)
        close()
        moveTo(12.0f, 4.04f)
        curveToRelative(0.83f, 1.2f, 1.48f, 2.53f, 1.91f, 3.96f)
        horizontalLineToRelative(-3.82f)
        curveToRelative(0.43f, -1.43f, 1.08f, -2.76f, 1.91f, -3.96f)
        close()
        moveTo(4.26f, 14.0f)
        curveTo(4.1f, 13.36f, 4.0f, 12.69f, 4.0f, 12.0f)
        reflectiveCurveToRelative(0.1f, -1.36f, 0.26f, -2.0f)
        horizontalLineToRelative(3.38f)
        curveToRelative(-0.08f, 0.66f, -0.14f, 1.32f, -0.14f, 2.0f)
        curveToRelative(0.0f, 0.68f, 0.06f, 1.34f, 0.14f, 2.0f)
        lineTo(4.26f, 14.0f)
        close()
        moveTo(5.08f, 16.0f)
        horizontalLineToRelative(2.95f)
        curveToRelative(0.32f, 1.25f, 0.78f, 2.45f, 1.38f, 3.56f)
        curveToRelative(-1.84f, -0.63f, -3.37f, -1.9f, -4.33f, -3.56f)
        close()
        moveTo(8.03f, 8.0f)
        lineTo(5.08f, 8.0f)
        curveToRelative(0.96f, -1.66f, 2.49f, -2.93f, 4.33f, -3.56f)
        curveTo(8.81f, 5.55f, 8.35f, 6.75f, 8.03f, 8.0f)
        close()
        moveTo(12.0f, 19.96f)
        curveToRelative(-0.83f, -1.2f, -1.48f, -2.53f, -1.91f, -3.96f)
        horizontalLineToRelative(3.82f)
        curveToRelative(-0.43f, 1.43f, -1.08f, 2.76f, -1.91f, 3.96f)
        close()
        moveTo(14.34f, 14.0f)
        lineTo(9.66f, 14.0f)
        curveToRelative(-0.09f, -0.66f, -0.16f, -1.32f, -0.16f, -2.0f)
        curveToRelative(0.0f, -0.68f, 0.07f, -1.35f, 0.16f, -2.0f)
        horizontalLineToRelative(4.68f)
        curveToRelative(0.09f, 0.65f, 0.16f, 1.32f, 0.16f, 2.0f)
        curveToRelative(0.0f, 0.68f, -0.07f, 1.34f, -0.16f, 2.0f)
        close()
        moveTo(14.59f, 19.56f)
        curveToRelative(0.6f, -1.11f, 1.06f, -2.31f, 1.38f, -3.56f)
        horizontalLineToRelative(2.95f)
        curveToRelative(-0.96f, 1.65f, -2.49f, 2.93f, -4.33f, 3.56f)
        close()
        moveTo(16.36f, 14.0f)
        curveToRelative(0.08f, -0.66f, 0.14f, -1.32f, 0.14f, -2.0f)
        curveToRelative(0.0f, -0.68f, -0.06f, -1.34f, -0.14f, -2.0f)
        horizontalLineToRelative(3.38f)
        curveToRelative(0.16f, 0.64f, 0.26f, 1.31f, 0.26f, 2.0f)
        reflectiveCurveToRelative(-0.1f, 1.36f, -0.26f, 2.0f)
        horizontalLineToRelative(-3.38f)
        close()
      }
    }
    return _language!!
  }

private var _terminal: ImageVector? = null

val Icons.Filled.Terminal: ImageVector
  get() {
    if (_terminal != null) return _terminal!!
    _terminal = materialIcon(name = "Filled.Terminal") {
      materialPath {
        moveTo(20.0f, 4.0f)
        horizontalLineTo(4.0f)
        curveTo(2.89f, 4.0f, 2.0f, 4.9f, 2.0f, 6.0f)
        verticalLineToRelative(12.0f)
        curveToRelative(0.0f, 1.1f, 0.89f, 2.0f, 2.0f, 2.0f)
        horizontalLineToRelative(16.0f)
        curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
        verticalLineTo(6.0f)
        curveTo(22.0f, 4.9f, 21.11f, 4.0f, 20.0f, 4.0f)
        close()
        moveTo(20.0f, 18.0f)
        horizontalLineTo(4.0f)
        verticalLineTo(8.0f)
        horizontalLineToRelative(16.0f)
        verticalLineTo(18.0f)
        close()
        moveTo(18.0f, 17.0f)
        horizontalLineToRelative(-6.0f)
        verticalLineToRelative(-2.0f)
        horizontalLineToRelative(6.0f)
        verticalLineTo(17.0f)
        close()
        moveTo(7.5f, 17.0f)
        lineToRelative(-1.41f, -1.41f)
        lineTo(8.67f, 13.0f)
        lineToRelative(-2.59f, -2.59f)
        lineTo(7.5f, 9.0f)
        lineToRelative(4.0f, 4.0f)
        lineTo(7.5f, 17.0f)
        close()
      }
    }
    return _terminal!!
  }
