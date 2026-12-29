/* The parent of everything a game starts:   libdgparent.so PROGRAM ARGUMENTS...
 *
 * Windows programs start each other and end; Linux then gives their children to process 1, which Android hides
 * from apps. Easy Anti-Cheat looks at the parent of the game and refuses when it finds none. This program takes
 * those children instead (PR_SET_CHILD_SUBREAPER) and stays until the last of them has ended. */
#include <errno.h>
#include <signal.h>
#include <stdio.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/wait.h>
#include <unistd.h>

int main( int argc, char **argv )
{
    int status, result = 0;
    pid_t first, pid;

    if (argc < 2) return 2;
    if (prctl( PR_SET_CHILD_SUBREAPER, 1, 0, 0, 0 )) fprintf( stderr, "dgparent: %s\n", strerror( errno ) );
    if ((first = fork()) < 0) { fprintf( stderr, "dgparent: %s\n", strerror( errno ) ); return 111; }
    if (!first)
    {
        execv( argv[1], argv + 1 );
        fprintf( stderr, "dgparent: %s: %s\n", argv[1], strerror( errno ) );
        _exit( 127 );
    }
    while ((pid = waitpid( -1, &status, 0 )) > 0 || errno == EINTR)
        if (pid == first) result = WIFEXITED( status ) ? WEXITSTATUS( status ) : 128 + WTERMSIG( status );
    return result;
}
