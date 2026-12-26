// Shares a local Minecraft port through the free e4mc relay. Protocol from e4mc (MIT, by vgskye).
import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.ChannelInputShutdownReadComplete;
import io.netty.channel.socket.nio.NioDatagramChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.quic.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

public class Relay {
  public static void main(String[] args) throws Exception {
    int port=Integer.parseInt(args[0]);
    var req=HttpRequest.newBuilder(URI.create("https://broker.e4mc.link/getBestRelay")).header("Accept","application/json").build();
    String info=HttpClient.newHttpClient().send(req,HttpResponse.BodyHandlers.ofString()).body();
    String host=field(info,"host");
    var m=Pattern.compile("\"port\"\\s*:\\s*(\\d+)").matcher(info);
    if(!m.find())throw new IllegalStateException("No relay: "+info);
    int relayPort=Integer.parseInt(m.group(1));
    var group=new MultiThreadIoEventLoopGroup(1,NioIoHandler.newFactory());
    var ssl=QuicSslContextBuilder.forClient().applicationProtocols("quiclime").build();
    var codec=new QuicClientCodecBuilder().sslContext(ssl)
      .sslEngineProvider(c->ssl.newEngine(c.alloc(),host,relayPort))
      .initialMaxStreamsBidirectional(512).maxIdleTimeout(10,TimeUnit.SECONDS)
      .initialMaxData(4611686018427387903L)
      .initialMaxStreamDataBidirectionalRemote(1250000).initialMaxStreamDataBidirectionalLocal(1250000)
      .build();
    Channel udp=new Bootstrap().group(group).channel(NioDatagramChannel.class).handler(codec).bind(0).sync().channel();
    QuicChannel quic=QuicChannel.newBootstrap(udp)
      .handler(new ChannelInboundHandlerAdapter())
      .streamHandler(new ChannelInitializer<QuicStreamChannel>(){ // one stream per player
        protected void initChannel(QuicStreamChannel player){player(player,port);}
      })
      .remoteAddress(new InetSocketAddress(InetAddress.getByName(host),relayPort))
      .connect().get();
    QuicStreamChannel control=quic.createStream(QuicStreamType.BIDIRECTIONAL,new ChannelInitializer<QuicStreamChannel>(){
      protected void initChannel(QuicStreamChannel ch){ch.pipeline().addLast(new Control());}
    }).sync().getNow();
    send(control,"{\"kind\":\"request_domain_assignment\"}");
    var parent=new Thread(()->{try{while(System.in.read()>=0){}}catch(Exception e){}System.exit(0);});
    parent.setDaemon(true);parent.start(); // exit when the game does
    quic.closeFuture().sync();
    System.out.println("Relay connection closed");
    System.exit(1);
  }
  static String field(String json,String key){
    var m=Pattern.compile("\""+key+"\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
    return m.find()?m.group(1):"";
  }
  static void send(Channel c,String json){
    byte[] b=json.getBytes(StandardCharsets.UTF_8);
    c.writeAndFlush(Unpooled.buffer().writeByte(b.length).writeBytes(b));
  }
  // control messages are one length byte, then JSON
  static class Control extends io.netty.handler.codec.ByteToMessageDecoder {
    protected void decode(ChannelHandlerContext ctx,ByteBuf in,java.util.List<Object> out){
      int n=in.getUnsignedByte(in.readerIndex());
      if(in.readableBytes()<n+1)return;
      in.skipBytes(1);
      String json=in.readCharSequence(n,StandardCharsets.UTF_8).toString();
      if(field(json,"kind").equals("domain_assignment_complete"))System.out.println("Domain assigned: "+field(json,"domain"));
    }
  }
  static void player(QuicStreamChannel player,int port){
    player.config().setAutoRead(false);
    new Bootstrap().group(player.eventLoop()).channel(NioSocketChannel.class)
      .option(ChannelOption.AUTO_READ,false)
      .handler(new Pipe(player))
      .connect("127.0.0.1",port).addListener((ChannelFutureListener)f->{
        if(!f.isSuccess()){player.close();return;}
        player.pipeline().addLast(new Pipe(f.channel()));
        player.read();f.channel().read();
      });
  }
  // copies bytes to the other side, reading more only once they are written
  static class Pipe extends ChannelInboundHandlerAdapter {
    final Channel to; Pipe(Channel to){this.to=to;}
    @Override public void channelRead(ChannelHandlerContext ctx,Object msg){
      to.writeAndFlush(msg).addListener((ChannelFutureListener)f->{if(f.isSuccess())ctx.read();else ctx.close();});
    }
    @Override public void channelInactive(ChannelHandlerContext ctx){to.writeAndFlush(Unpooled.EMPTY_BUFFER).addListener(ChannelFutureListener.CLOSE);}
    @Override public void userEventTriggered(ChannelHandlerContext ctx,Object e){if(e==ChannelInputShutdownReadComplete.INSTANCE)ctx.close();}
    @Override public void exceptionCaught(ChannelHandlerContext ctx,Throwable e){ctx.close();}
  }
}
