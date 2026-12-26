import contextlib, io, os, sys, time, traceback

def run(code, workdir):
    out = io.StringIO()
    end = time.time() + 10
    def trace(frame, event, arg):
        if time.time() > end:
            raise TimeoutError("lebih dari 10 detik")
        return trace
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
        try:
            os.chdir(workdir)
            sys.settrace(trace)
            exec(code, {"__name__": "__main__"})
        except BaseException:
            traceback.print_exc(limit=5)
        finally:
            sys.settrace(None)
    return out.getvalue()[-4000:] or "(tanpa output)"
