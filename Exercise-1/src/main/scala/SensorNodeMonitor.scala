import org.apache.pekko.actor.typed.{ActorRef, Behavior}
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.cluster.{Member, UniqueAddress}
import org.apache.pekko.cluster.ClusterEvent.{ClusterDomainEvent, MemberRemoved, ReachableMember, UnreachableMember}
import org.apache.pekko.cluster.typed.{Cluster, Subscribe}

object SensorNodeMonitor {
  def apply(alarm: ActorRef[AlarmSystem.AlarmSystemCommand], sensorNames: List[String] ): Behavior[ClusterDomainEvent] = Behaviors.setup { ctx =>
    val subscriptions = Cluster(ctx.system).subscriptions
    subscriptions ! Subscribe(ctx.self, classOf[UnreachableMember])
    subscriptions ! Subscribe(ctx.self, classOf[ReachableMember])
    subscriptions ! Subscribe(ctx.self, classOf[MemberRemoved])
    monitoring(alarm, sensorNames, Set.empty)
  }

  private def monitoring( alarm: ActorRef[AlarmSystem.AlarmSystemCommand], sensorNames: List[String], unavailable: Set[UniqueAddress] ): Behavior[ClusterDomainEvent] = Behaviors.receiveMessage {
    case UnreachableMember(member) => disconnected(alarm, sensorNames, unavailable, member)
    case MemberRemoved(member, _) => disconnected(alarm, sensorNames, unavailable, member)
    case ReachableMember(member) => monitoring(alarm, sensorNames, unavailable - member.uniqueAddress)
    case _ => Behaviors.same
  }

  private def disconnected( alarm: ActorRef[AlarmSystem.AlarmSystemCommand], sensorNames: List[String], unavailable: Set[UniqueAddress], member: Member ): Behavior[ClusterDomainEvent] = {
    if (member.hasRole(NodeRole.Sensors.configName) && !unavailable.contains(member.uniqueAddress)) {
      // losing a sensor node is treated as a fault of the sensor subsystem, even if another node can host its entities.
      sensorNames.foreach(name => alarm ! AlarmSystem.Disconnected(name))
      monitoring(alarm, sensorNames, unavailable + member.uniqueAddress)
    } else {
      Behaviors.same
    }
  }
}
