// WebGL2 is OpenGL ES 3.0. The GL render device (written for desktop GL, trimmed for ES 3.2 on Android) names two later functions
// that WebGL2 has no equivalent of. MSAA stays off in the browser and the debug layer is never on, so nothing needs them.
#include <GLES3/gl32.h>

extern "C" {
void GL_APIENTRY glTexStorage2DMultisample(GLenum, GLsizei, GLenum, GLsizei, GLsizei, GLboolean) {}
void GL_APIENTRY glObjectLabel(GLenum, GLuint, GLsizei, const GLchar*) {}
}
