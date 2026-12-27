import sys, pyarrow.parquet as pq
f = pq.ParquetFile(sys.argv[1]); out = sys.stdout.buffer
for b in f.iter_batches(batch_size=2000, columns=['text']):
    for t in b.column(0).to_pylist():
        if t: out.write(t.replace('\r','\n').replace('\n\n','\n').encode('utf-8','ignore')+b'\n\n')
