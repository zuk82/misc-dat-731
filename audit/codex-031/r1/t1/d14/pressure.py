"""External cgroup counters; no workload changes or sampling in the app."""
import pathlib,time,sys
root=pathlib.Path('/sys/fs/cgroup')
print('mono_ns usage_us nrThrottled throttled_us pressureSome_us',flush=True)
while not pathlib.Path(sys.argv[1]).exists():
    c=dict(line.split() for line in (root/'cpu.stat').read_text().splitlines())
    load=(root/'cpu.pressure').read_text().splitlines()[0].split('total=')[-1] if (root/'cpu.pressure').exists() else "NA"
    print(time.monotonic_ns(),c['usage_usec'],c['nr_throttled'],c['throttled_usec'],load,flush=True)
    time.sleep(.1)
