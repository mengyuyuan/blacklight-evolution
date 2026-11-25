package com.codex.blacklight.client;

/** Geometry shared by labels, values, silhouettes and hit testing. All sizes in GUI pixels. */
record ManifestLayout(int width,int columns,int rows,int height) {
    static ManifestLayout fit(int w,int count,int availableHeight){
        int max=Math.max(1,w/38),cols=Math.min(Math.max(1,count),Math.max(1,w/91));
        while(cols<max&&cols<count&&Math.ceilDiv(count,cols)*43>availableHeight)cols++;
        int rows=Math.ceilDiv(count,cols);
        return new ManifestLayout(w,cols,rows,Math.clamp(availableHeight/Math.max(1,rows),34,62));
    }
    int left(int i){return (i%columns)*width/columns;}
    int right(int i){return (i%columns+1)*width/columns-2;}
    int top(int i){return i/columns*height;}
    static int numberCenter(int w,int i){int name=Math.min(87,w/3);return name+(w-name)*(2*i+1)/8;}
}
