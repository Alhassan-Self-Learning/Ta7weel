/* Starts Python with the program named first on the command line. The app runs this file as a process of its own.
 *
 * Android only lets an app run files from the folder of its native libraries, and only puts files there that are
 * called lib*.so. So everything Python needs is in that folder under such a name, and nothing has to be unpacked. */
#include <Python.h>
#include <limits.h>
#include <string.h>
#include <unistd.h>

static void require(PyStatus status, PyConfig *config) {
    if (PyStatus_Exception(status)) {
        PyConfig_Clear(config);
        Py_ExitStatusException(status);
    }
}

int main(int count, char **words) {
    char folder[PATH_MAX];
    ssize_t length = readlink("/proc/self/exe", folder, sizeof folder - 1);
    if (length <= 0 || count < 2) return 2;
    folder[length] = 0;
    *strrchr(folder, '/') = 0;
    char library[PATH_MAX + 32];
    /* The standard library, as a zip file. */
    snprintf(library, sizeof library, "%s/libpythonlib.so", folder);

    PyConfig config;
    /* Isolated: no settings from the environment, and nothing from the current folder. */
    PyConfig_InitIsolatedConfig(&config);
    config.parse_argv = 0;
    require(PyConfig_SetBytesString(&config, &config.home, folder), &config);
    require(PyConfig_SetBytesString(&config, &config.program_name, words[0]), &config);
    require(PyConfig_SetBytesString(&config, &config.run_filename, words[1]), &config);
    require(PyConfig_SetBytesArgv(&config, count - 1, words + 1), &config);
    wchar_t *place = Py_DecodeLocale(library, NULL);
    if (place == NULL) return 2;
    config.module_search_paths_set = 1;
    require(PyWideStringList_Append(&config.module_search_paths, place), &config);
    PyMem_RawFree(place);
    require(Py_InitializeFromConfig(&config), &config);
    PyConfig_Clear(&config);
    return Py_RunMain();
}
