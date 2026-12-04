import { useState } from 'react'
import { Button, Text, View } from 'react-native'
import { One } from 'one'

export default function Index() {
  const [position, setPosition] = useState('Tap to show where you are')

  async function showPosition() {
    const status = await One.Location.requestWhenInUsePermission()
    if (status !== 'whenInUse' && status !== 'always') {
      setPosition(`Location permission: ${status}`)
      return
    }
    const { latitude, longitude } = await One.Location.getCurrentPosition()
    setPosition(`${latitude}, ${longitude}`)
  }

  return (
    <View
      style={{
        flex: 1,
        alignSelf: 'center',
        justifyContent: 'center',
        alignItems: 'center',
        minHeight: '100%',
      }}
    >
      <Text>{position}</Text>
      <Button title="Where am I?" onPress={showPosition} />
    </View>
  )
}
