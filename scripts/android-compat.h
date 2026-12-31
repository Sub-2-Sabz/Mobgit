/* Android's C library has no thread cancellation, which git calls around fork().
 * Force-included into the git build. Deliberately includes no headers, so that
 * git's own feature macros still come first. */
#ifndef MOBGIT_ANDROID_COMPAT_H
#define MOBGIT_ANDROID_COMPAT_H
#ifndef __ASSEMBLER__
#define PTHREAD_CANCEL_DISABLE 1
static inline int pthread_setcancelstate(int state, int *old)
{
	(void)state;
	if (old)
		*old = 0;
	return 0;
}
#endif
#endif
