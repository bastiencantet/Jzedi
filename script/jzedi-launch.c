#include <mach-o/dyld.h>
#include <limits.h>
#include <libgen.h>
#include <stdlib.h>
#include <stdio.h>
#include <unistd.h>
int main(int argc, char **argv) {
    char executable[PATH_MAX], resolved[PATH_MAX], runtime[PATH_MAX], core[PATH_MAX];
    uint32_t length = sizeof(executable);
    if (_NSGetExecutablePath(executable, &length) || !realpath(executable, resolved)) return 1;
    char *directory = dirname(resolved);
    if (snprintf(runtime, sizeof(runtime), "%s/../Resources/runtime", directory) >= sizeof(runtime) ||
        snprintf(core, sizeof(core), "%s/jzedi-core", directory) >= sizeof(core)) return 1;
    if (chdir(runtime)) { perror("Jzedi resources"); return 1; }
    argv[0] = core;
    execv(core, argv);
    perror("Jzedi executable");
    return 1;
}
